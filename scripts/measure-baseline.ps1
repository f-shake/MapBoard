<#
.SYNOPSIS
    测量三项性能基线并落盘：①冷启动到就绪 ②带 129 MB 工程启动到就绪 ③关闭到进程退出。

.DESCRIPTION
    B0 建立基线，B1 记录、后续批次复测（不劣于基线 ±10%）。
    不用 UI 自动化：程序在 MainWindow.InitializeAsync 末尾写固定前缀的日志锚点
    “性能锚点:主窗口就绪 <ISO 时间>”，本脚本以进程创建到该锚点出现的墙钟时间计时。
    全部测量在仓库外的手测副本上进行（prepare-testenv.ps1 生成），不碰真实 %LocalAppData%\MapBoard。

.PARAMETER TestRoot
    副本根目录，默认 C:\Running\MapBoard-test。

.PARAMETER Runs
    每个场景重复次数（取中位数），默认 3。

.PARAMETER TimeoutSeconds
    单次启动到就绪的超时秒数，默认 120。

.PARAMETER OutFile
    结果文件，默认 docs/refactor/baseline-perf.json。
#>
[CmdletBinding()]
param(
    [string]$TestRoot = 'C:\Running\MapBoard-test',
    [int]$Runs = 3,
    [int]$TimeoutSeconds = 120,
    [string]$OutFile
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$appDir = Join-Path $TestRoot 'app'
$exePath = Join-Path $appDir 'MapBoard.exe'
$logPath = Join-Path $appDir 'Logs\MapBoard.log'
$dataDir = Join-Path $appDir 'Data'
$anchor = '性能锚点:主窗口就绪'
$realDataPath = Join-Path $env:LOCALAPPDATA 'MapBoard'

if ([string]::IsNullOrWhiteSpace($OutFile)) {
    $OutFile = Join-Path $repoRoot 'docs\refactor\baseline-perf.json'
}
$OutFile = [System.IO.Path]::GetFullPath($OutFile)
$outDirectory = Split-Path -Parent $OutFile
if (-not (Test-Path $outDirectory)) {
    New-Item -ItemType Directory -Path $outDirectory -Force | Out-Null
}

# 关闭窗口用：给进程的所有顶层窗口发 WM_CLOSE（主窗口上可能有模态对话框）
Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;

public static class WindowCloser
{
    private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint processId);

    [DllImport("user32.dll", SetLastError = true)]
    private static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam);

    public static void CloseAll(uint processId)
    {
        const uint WM_CLOSE = 0x0010;
        EnumWindows((hWnd, lParam) =>
        {
            uint owner;
            GetWindowThreadProcessId(hWnd, out owner);
            if (owner == processId)
            {
                PostMessage(hWnd, WM_CLOSE, IntPtr.Zero, IntPtr.Zero);
            }
            return true;
        }, IntPtr.Zero);
    }
}
"@

if (-not (Test-Path $exePath)) {
    throw "找不到副本程序：$exePath。请先运行 scripts\prepare-testenv.ps1。"
}
if (-not (Test-Path (Join-Path $appDir 'CONFIG_HERE'))) {
    throw "副本缺少 CONFIG_HERE，拒绝在非便携副本上测量：$appDir"
}

$running = @(Get-Process -Name MapBoard -ErrorAction SilentlyContinue)
if ($running.Count -gt 0) {
    throw "已有 MapBoard 进程在运行（PID: $($running.Id -join ',')），会占用单实例端口 23456，请先关闭。"
}

function Clear-Log {
    if (Test-Path $logPath) {
        Remove-Item -LiteralPath $logPath -Force
    }
}

function Get-RealDataStamp {
    $paths = @(
        (Join-Path $realDataPath 'config.json'),
        (Join-Path $realDataPath 'Data\layers.geodatabase')
    )
    $stamps = @()
    foreach ($p in $paths) {
        if (Test-Path $p) { $stamps += (Get-Item $p).LastWriteTimeUtc.Ticks } else { $stamps += -1 }
    }
    return $stamps -join ','
}

function Remove-DirectoryWithRetry {
    param([string]$Path)
    for ($attempt = 1; $attempt -le 40; $attempt++) {
        try {
            if (Test-Path $Path) {
                Remove-Item -LiteralPath $Path -Recurse -Force
            }
            return
        }
        catch {
            # 上一次被强杀的程序可能还握着数据库文件句柄，等它释放
            Start-Sleep -Milliseconds 500
        }
    }
    throw "无法删除目录（仍被占用）：$Path"
}

function Reset-ToColdState {
    # 冷启动：没有工程数据，程序启动时新建空库
    Remove-DirectoryWithRetry -Path $dataDir
}

function Reset-ToProjectState {
    & (Join-Path $PSScriptRoot 'restore-testdata.ps1') -TestRoot $TestRoot
}

function Measure-OneRun {
    param([string]$ScenarioName)

    Clear-Log
    $stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
    $process = Start-Process -FilePath $exePath -WorkingDirectory $appDir -PassThru
    $ready = $false
    try {
        while ($stopwatch.Elapsed.TotalSeconds -lt $TimeoutSeconds) {
            Start-Sleep -Milliseconds 100
            if (Test-Path $logPath) {
                $content = Get-Content -LiteralPath $logPath -Raw -ErrorAction SilentlyContinue
                if ($content -and $content.Contains($anchor)) {
                    $ready = $true
                    break
                }
            }
            if ($process.HasExited) {
                break
            }
        }
        $stopwatch.Stop()

        if (-not $ready) {
            return [pscustomobject]@{
                Scenario    = $ScenarioName
                Ok          = $false
                ShutdownOk  = $false
                StartMs     = $null
                ShutdownMs  = $null
                MemoryMb    = $null
                HandleCount = $null
                ThreadCount = $null
                Detail      = if ($process.HasExited) { "进程提前退出（退出码 $($process.ExitCode)）" } else { "等待锚点超时（$TimeoutSeconds 秒）" }
            }
        }

        $startMs = [int]$stopwatch.Elapsed.TotalMilliseconds

        # 便携模式校验：日志里的程序目录必须是副本目录
        $logContent = Get-Content -LiteralPath $logPath -Raw
        if (-not $logContent.Contains($appDir)) {
            return [pscustomobject]@{
                Scenario    = $ScenarioName
                Ok          = $false
                ShutdownOk  = $false
                StartMs     = $null
                ShutdownMs  = $null
                MemoryMb    = $null
                HandleCount = $null
                ThreadCount = $null
                Detail      = '日志中未出现副本目录，便携模式未生效'
            }
        }

        # 关闭前记录进程资源（计划要求：关闭超时时记录内存/句柄/线程，便于判断是否真卡住）
        try {
            $process.Refresh()
            $memoryMb = [Math]::Round($process.WorkingSet64 / 1MB, 1)
            $handleCount = $process.HandleCount
            $threadCount = $process.Threads.Count
        }
        catch {
            $memoryMb = $null
            $handleCount = $null
            $threadCount = $null
        }

        # 关闭到进程退出（计划要求上限 10 秒，超时判失败）。
        # 主窗口上可能盖着模态对话框（样本配置里有指向本机已删除图片的底图，启动会弹“部分底图加载失败”），
        # 只对主窗口发 WM_CLOSE 会被模态框挡住，所以给该进程的所有顶层窗口都发一次 WM_CLOSE。
        $closeWatch = [System.Diagnostics.Stopwatch]::StartNew()
        $exited = $false
        while ($closeWatch.Elapsed.TotalSeconds -lt 10) {
            if ($process.HasExited) {
                $exited = $true
                break
            }
            [WindowCloser]::CloseAll([uint32]$process.Id)
            Start-Sleep -Milliseconds 250
        }
        $closeWatch.Stop()
        $shutdownMs = if ($exited) { [int]$closeWatch.Elapsed.TotalMilliseconds } else { $null }
        if (-not $exited) {
            try { $process.Kill() } catch { }
            $null = $process.WaitForExit(5000)
        }

        return [pscustomobject]@{
            Scenario    = $ScenarioName
            Ok          = $true
            ShutdownOk  = $exited
            StartMs     = $startMs
            ShutdownMs  = $shutdownMs
            MemoryMb    = $memoryMb
            HandleCount = $handleCount
            ThreadCount = $threadCount
            Detail      = if ($exited) { '' } else { '关闭超时（>10 秒），已强制结束，按失败计' }
        }
    }
    finally {
        if (-not $process.HasExited) {
            try { $process.Kill() } catch { }
            $null = $process.WaitForExit(8000)
        }
    }
}

function Get-Median {
    param([double[]]$Values)
    if ($Values.Count -eq 0) { return $null }
    $sorted = $Values | Sort-Object
    $middle = [int][Math]::Floor($sorted.Count / 2)
    if ($sorted.Count % 2 -eq 1) { return $sorted[$middle] }
    return [Math]::Round(($sorted[$middle - 1] + $sorted[$middle]) / 2, 0)
}

$realStampBefore = Get-RealDataStamp
$results = [ordered]@{}
$raw = [ordered]@{}

foreach ($scenario in @(
        @{ Name = 'coldStart'; Prepare = 'cold' },
        @{ Name = 'loadProject'; Prepare = 'project' })) {
    # 注意：变量名不能叫 $runs——PowerShell 变量大小写不敏感，会和参数 $Runs 撞成同一个 [int] 变量
    $runRecords = @()
    Write-Host "==> 场景 $($scenario.Name)" -ForegroundColor Cyan
    for ($i = 1; $i -le $Runs; $i++) {
        if ($scenario.Prepare -eq 'cold') { Reset-ToColdState } else { Reset-ToProjectState }
        $result = Measure-OneRun -ScenarioName $scenario.Name
        if (-not $result.Ok) {
            Write-Host "  第 $i 次失败：$($result.Detail)" -ForegroundColor Red
            $runRecords += [pscustomobject]@{
                run = $i; ok = $false; shutdownOk = $false; startMs = $null; shutdownMs = $null
                memoryMb = $null; handleCount = $null; threadCount = $null; detail = $result.Detail
            }
            continue
        }
        if ($result.ShutdownOk) {
            Write-Host ("  第 {0} 次：启动 {1} ms，关闭 {2} ms" -f $i, $result.StartMs, $result.ShutdownMs)
        }
        else {
            Write-Host ("  第 {0} 次：启动 {1} ms；关闭失败：{2}" -f $i, $result.StartMs, $result.Detail) -ForegroundColor Red
        }
        $runRecords += [pscustomobject]@{
            run = $i; ok = $true; shutdownOk = $result.ShutdownOk; startMs = $result.StartMs; shutdownMs = $result.ShutdownMs
            memoryMb = $result.MemoryMb; handleCount = $result.HandleCount; threadCount = $result.ThreadCount; detail = $result.Detail
        }
    }

    $okStart = @($runRecords | Where-Object { $_.ok } | ForEach-Object { [double]$_.startMs })
    $okShutdown = @($runRecords | Where-Object { $_.ok -and $_.shutdownOk } | ForEach-Object { [double]$_.shutdownMs })
    $results[$scenario.Name] = [ordered]@{
        runs             = $runRecords
        medianStartMs    = Get-Median -Values $okStart
        medianShutdownMs = Get-Median -Values $okShutdown
        # 启动失败与关闭超时都算失败（计划 §2.8：关闭超过 10 秒即判失败）
        failedRuns       = @($runRecords | Where-Object { -not ($_.ok -and $_.shutdownOk) }).Count
    }
    $raw[$scenario.Name] = $runRecords
}

$realStampAfter = Get-RealDataStamp
$realDataTouched = $realStampBefore -ne $realStampAfter
if ($realDataTouched) {
    Write-Host '警告：真实数据目录 %LocalAppData%\MapBoard 的时间戳发生了变化，测量环境可能不干净！' -ForegroundColor Red
}

$payload = [ordered]@{
    generatedAt     = (Get-Date).ToString('O')
    note            = 'B0 建立的性能基线：三项各 3 次取中位数；后续批次复测不劣于本值（±10% 抖动）。由 scripts\measure-baseline.ps1 生成。'
    anchor          = $anchor
    runsPerScenario = $Runs
    realDataTouched = $realDataTouched
    scenarios       = $results
}
$failedTotal = 0
foreach ($name in $results.Keys) {
    $failedTotal += [int]$results[$name].failedRuns
}

$writePath = $OutFile
if ($failedTotal -gt 0 -or $realDataTouched) {
    # 有失败项时不覆盖已入库基线（否则“B1 复测不劣于基线”的门禁会被坏数据污染），另写一份供排查
    $writePath = "$OutFile.failed.json"
}
$payload | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath $writePath -Encoding utf8

Write-Host ''
Write-Host '====== 性能基线汇总 ======' -ForegroundColor Yellow
foreach ($name in $results.Keys) {
    $r = $results[$name]
    Write-Host ("{0}: 启动中位数 {1} ms，关闭中位数 {2} ms，失败 {3} 次" -f $name, $r.medianStartMs, $r.medianShutdownMs, $r.failedRuns)
}

if ($failedTotal -eq 0 -and -not $realDataTouched) {
    Write-Host "已写入：$OutFile" -ForegroundColor Green
    exit 0
}

Write-Host "本次有失败项（$failedTotal 次）或真实数据目录被写，未覆盖已入库基线；结果写入：$writePath" -ForegroundColor Red
exit 1
