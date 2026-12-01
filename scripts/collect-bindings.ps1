<#
.SYNOPSIS
    采集桌面端“数据绑定错误”基线，写入 docs/refactor/baseline-bindings.json。

.DESCRIPTION
    B1 建立口径（见 docs/refactor/2026-12-B1-plan.md §2.4）：程序在 MAPBOARD_BINDING_DIAG=1 时
    把 WPF 数据绑定错误计数与前 200 条明细写进副本的 Logs\binding-errors.log，退出时写汇总行；
    本脚本只负责“起一次、关掉、读汇总、落盘”。

    口径边界：只覆盖“启动 + 主窗口就绪”路径可达的绑定；46 个 XAML 视图里的对话框/面板
    要在各自批次的验证中触发后才计入（见计划 §2.4 与 Q3 裁决）。

    全部动作在仓库外的手测副本上进行，不写真实 %LocalAppData%\MapBoard。

.PARAMETER TestRoot
    副本根目录，默认 C:\Running\MapBoard-test。

.PARAMETER TimeoutSeconds
    等待“主窗口就绪”锚点的超时秒数，默认 120。

.PARAMETER OutFile
    结果文件，默认 docs/refactor/baseline-bindings.json。

.PARAMETER RefreshCopy
    先用最新构建产物重建副本（默认只在副本缺失或产物更新时重建）。
#>
[CmdletBinding()]
param(
    [string]$TestRoot = 'C:\Running\MapBoard-test',
    [int]$TimeoutSeconds = 120,
    [string]$OutFile,
    [switch]$RefreshCopy
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$appDir = Join-Path $TestRoot 'app'
$exePath = Join-Path $appDir 'MapBoard.exe'
$logPath = Join-Path $appDir 'Logs\MapBoard.log'
$diagPath = Join-Path $appDir 'Logs\binding-errors.log'
$anchor = '性能锚点:主窗口就绪'
$realDataPath = Join-Path $env:LOCALAPPDATA 'MapBoard'
$builtExe = Join-Path $repoRoot 'Generation\Debug\MapBoard.exe'

if ([string]::IsNullOrWhiteSpace($OutFile)) {
    $OutFile = Join-Path $repoRoot 'docs\refactor\baseline-bindings.json'
}
$OutFile = [System.IO.Path]::GetFullPath($OutFile)
$outDirectory = Split-Path -Parent $OutFile
if (-not (Test-Path $outDirectory)) {
    New-Item -ItemType Directory -Path $outDirectory -Force | Out-Null
}

# 关闭程序用：给该进程的所有顶层窗口发 WM_CLOSE。样本配置里有指向本机已删除图片的底图，
# 启动会弹“部分底图加载失败”模态框，只关主窗口会被模态框挡住。
Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;

public static class BindingWindowCloser
{
    private delegate bool EnumWindowsProc(IntPtr hWnd, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern bool EnumWindows(EnumWindowsProc lpEnumFunc, IntPtr lParam);

    [DllImport("user32.dll")]
    private static extern uint GetWindowThreadProcessId(IntPtr hWnd, out uint lpdwProcessId);

    [DllImport("user32.dll")]
    private static extern bool PostMessage(IntPtr hWnd, uint msg, IntPtr wParam, IntPtr lParam);

    private const uint WM_CLOSE = 0x0010;

    public static void CloseAll(uint processId)
    {
        EnumWindows(delegate (IntPtr hWnd, IntPtr lParam)
        {
            uint pid;
            GetWindowThreadProcessId(hWnd, out pid);
            if (pid == processId)
            {
                PostMessage(hWnd, WM_CLOSE, IntPtr.Zero, IntPtr.Zero);
            }
            return true;
        }, IntPtr.Zero);
    }
}
"@ -ErrorAction SilentlyContinue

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

if (-not (Test-Path $exePath)) {
    throw "副本不存在：$exePath。先跑 scripts\prepare-testenv.ps1。"
}

$needRefresh = $RefreshCopy -or -not (Test-Path (Join-Path $appDir 'CONFIG_HERE'))
if (-not $needRefresh -and (Test-Path $builtExe)) {
    $sourceWrite = (Get-Item $builtExe).LastWriteTimeUtc
    $copyWrite = (Get-Item $exePath).LastWriteTimeUtc
    $needRefresh = $sourceWrite -gt $copyWrite
}

if ($needRefresh) {
    Write-Host '副本已过期，重建中（构建产物复制 + 种子数据还原）...' -ForegroundColor Cyan
    & (Join-Path $PSScriptRoot 'prepare-testenv.ps1') -TestRoot $TestRoot
    if (-not $?) { throw 'prepare-testenv.ps1 失败' }
}
else {
    Write-Host '副本已是最新，仅还原种子数据...' -ForegroundColor Cyan
    & (Join-Path $PSScriptRoot 'restore-testdata.ps1') -TestRoot $TestRoot
    if (-not $?) { throw 'restore-testdata.ps1 失败' }
}

if (-not (Test-Path $logPath)) {
    # 首次运行时程序还没写过日志，等一下创建
    New-Item -ItemType Directory -Path (Split-Path -Parent $logPath) -Force | Out-Null
}

$stampBefore = Get-RealDataStamp

# 日志是 log4net 的“追加”文件，不清掉的话上一次运行留下的“主窗口就绪”锚点会让本次
# 启动 100 ms 内就判成就绪（measure-baseline.ps1 的 Clear-Log 就是为这个加的）。
function Clear-Log {
    param([string]$Path)
    if (Test-Path $Path) {
        Remove-Item -LiteralPath $Path -Force -ErrorAction SilentlyContinue
    }
}

# 只清理“副本里那个 exe”的残留进程：用户自己开着的画板不能被杀，但残留副本进程会占住单实例 IPC，
# 让本次启动被挡回（然后报一个误导性的“程序可能被强杀”）。
function Clear-CopyProcesses {
    $expected = [System.IO.Path]::GetFullPath($exePath)
    foreach ($p in Get-Process -Name MapBoard -ErrorAction SilentlyContinue) {
        try {
            if ($p.MainModule -and [string]::Equals([System.IO.Path]::GetFullPath($p.MainModule.FileName), $expected, [System.StringComparison]::OrdinalIgnoreCase)) {
                $p.Kill($true)
                $null = $p.WaitForExit(5000)
            }
        }
        catch {
        }
        finally {
            $p.Dispose()
        }
    }
}

Clear-CopyProcesses
Clear-Log -Path $logPath
Clear-Log -Path $diagPath

# 让子进程继承诊断开关（只影响本次启动，随后还原）
$previousDiag = $env:MAPBOARD_BINDING_DIAG
$env:MAPBOARD_BINDING_DIAG = '1'

$process = $null
try {
    $stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
    $process = Start-Process -FilePath $exePath -WorkingDirectory $appDir -PassThru

    $ready = $false
    while ($stopwatch.Elapsed.TotalSeconds -lt $TimeoutSeconds) {
        Start-Sleep -Milliseconds 100
        if (Test-Path $logPath) {
            $content = Get-Content -LiteralPath $logPath -Raw -ErrorAction SilentlyContinue
            if ($content -and $content.Contains($anchor)) {
                $ready = $true
                break
            }
        }
        if ($process.HasExited) { break }
    }
    $stopwatch.Stop()

    if (-not $ready) {
        throw ("等待主窗口就绪超时（$TimeoutSeconds 秒）。日志：$logPath")
    }

    # 稳定一小段时间，让启动阶段的绑定错误全部产生
    Start-Sleep -Seconds 3

    $closeWatch = [System.Diagnostics.Stopwatch]::StartNew()
    while ($closeWatch.Elapsed.TotalSeconds -lt 15) {
        if ($process.HasExited) { break }
        [BindingWindowCloser]::CloseAll([uint32]$process.Id)
        Start-Sleep -Milliseconds 250
    }
    if (-not $process.HasExited) {
        try { $process.Kill() } catch { }
        throw '程序未在 15 秒内关闭，绑定诊断的汇总行可能没写出来'
    }
}
finally {
    if ($process -and -not $process.HasExited) {
        try { $process.Kill() } catch { }
        $null = $process.WaitForExit(8000)
    }
    $env:MAPBOARD_BINDING_DIAG = $previousDiag
}

if (-not (Test-Path $diagPath)) {
    throw "未生成绑定诊断文件：$diagPath（检查 MAPBOARD_BINDING_DIAG 是否生效）。程序日志：$logPath"
}

$diag = Get-Content -LiteralPath $diagPath -Raw
$match = [regex]::Match($diag, '绑定诊断汇总：Warning=(\d+) Error=(\d+)')
if (-not $match.Success) {
    throw "绑定诊断文件里没有汇总行（程序可能被强杀）：$diagPath"
}

$warning = [int]$match.Groups[1].Value
$errorCount = [int]$match.Groups[2].Value

$stampAfter = Get-RealDataStamp
if ($stampBefore -ne $stampAfter) {
    throw "真实数据目录被写入！测前=$stampBefore 测后=$stampAfter"
}

$sdkVersion = (& dotnet --version).Trim()
$props = Get-Content -LiteralPath (Join-Path $repoRoot 'Directory.Packages.props') -Raw
$esriMatch = [regex]::Match($props, 'Esri\.ArcGISRuntime" Version="([^"]+)"')

$payload = [ordered]@{
    generatedAt      = (Get-Date).ToString('O')
    sdkVersion       = $sdkVersion
    esriVersion      = if ($esriMatch.Success) { $esriMatch.Groups[1].Value } else { 'unknown' }
    scope            = '启动 + 主窗口就绪（不含对话框/面板；逐视图随各自批次清零）'
    warning          = $warning
    error            = $errorCount
    logRelativePath  = 'Logs/binding-errors.log'
    realDataTouched  = $false
    note             = '由 scripts/collect-bindings.ps1 生成；口径见 docs/refactor/2026-12-B1-plan.md §2.4。各批要求本批改动视图计数 = 0。'
}
$payload | ConvertTo-Json -Depth 4 | Set-Content -Path $OutFile -Encoding utf8

Write-Host ''
Write-Host ("绑定错误基数：Warning={0} Error={1}" -f $warning, $errorCount) -ForegroundColor Green
Write-Host ("已写入：" + $OutFile)
Write-Host ("明细：" + $diagPath)
Write-Host '真实数据目录时间戳未变化。'
exit 0
