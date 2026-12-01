<#
.SYNOPSIS
    UI 自动化冒烟入口（FlaUI + UIA3）。

.DESCRIPTION
    在仓库外的便携副本上真实启动程序，用 UI Automation 检查“窗口层”的行为：
    主窗口出现、启动期提示框文案、损坏数据隔离提示、关闭时长、单实例。
    用例工程是 MapBoard.UiTests，不引用 MapBoard.UI，纯黑盒。

    为什么和 verify.ps1 分开：
    - 需要已登录且未锁屏的交互式桌面会话（锁屏 / RDP 断开时 UIA 不可靠）；
    - 要真实加载 ArcGIS 运行时并起 GUI，一轮约 1 分钟，不适合每次构建都跑。

    真实 %LocalAppData%\MapBoard 全程只读：脚本前后按整棵树（文件数 / 最大写入时间 / 总字节）比对，变了就判失败。

.PARAMETER Refresh
    强制重建程序副本（构建输出 → C:\Running\MapBoard-test\app）。默认只在副本缺失或过旧时重建。

.PARAMETER SkipBuild
    跳过构建，直接用现有产物跑（调试脚本本身时用）。

.PARAMETER Filter
    传给 dotnet test 的 --filter 表达式，例如 "FullyQualifiedName~DataQuarantineTests"。

.EXAMPLE
    .\scripts\verify-ui.ps1
    .\scripts\verify-ui.ps1 -Filter "FullyQualifiedName~StartupShutdownTests"
#>
[CmdletBinding()]
param(
    [switch]$Refresh,
    [switch]$SkipBuild,
    [string]$Filter = ''
)

$ErrorActionPreference = 'Stop'
$env:DOTNET_CLI_UI_LANGUAGE = 'en'

$repoRoot = Split-Path -Parent $PSScriptRoot
$buildDir = Join-Path $repoRoot 'Generation\Debug'
$testRoot = 'C:\Running\MapBoard-test'
$appDir = Join-Path $testRoot 'app'
$appExe = Join-Path $appDir 'MapBoard.exe'
$uiProject = Join-Path $repoRoot 'MapBoard.UI\MapBoard.UI.csproj'
$testProject = Join-Path $repoRoot 'MapBoard.UiTests\MapBoard.UiTests.csproj'
$realDataPath = Join-Path $env:LOCALAPPDATA 'MapBoard'

if ($appDir -match 'LocalAppData' -or $testRoot -eq $realDataPath) {
    throw "副本目录不能是真实数据目录：$appDir"
}

function Get-RealDataStamp {
    # 整棵树取“文件数 + 最大最后写入时间 + 总字节数”，而不是只看两个文件：
    # 非便携模式最先写的是 Logs\MapBoard.log，只看 config.json / layers.geodatabase 会漏报。
    if (-not (Test-Path -LiteralPath $realDataPath)) {
        return 'absent'
    }

    $count = 0
    $bytes = 0
    $maxTicks = 0
    foreach ($file in Get-ChildItem -LiteralPath $realDataPath -Recurse -File -ErrorAction SilentlyContinue) {
        $count++
        $bytes += $file.Length
        if ($file.LastWriteTimeUtc.Ticks -gt $maxTicks) {
            $maxTicks = $file.LastWriteTimeUtc.Ticks
        }
    }

    return "$count|$maxTicks|$bytes"
}

function Kill-TestCopyProcesses {
    $resolved = [System.IO.Path]::GetFullPath($appExe)
    $killed = @()
    foreach ($process in Get-Process MapBoard -ErrorAction SilentlyContinue) {
        try {
            $path = $process.MainModule.FileName
            if ($path -and ([System.IO.Path]::GetFullPath($path) -ieq $resolved)) {
                Stop-Process -Id $process.Id -Force
                $killed += $process.Id
            }
        }
        catch {
            # 读不到 MainModule 的进程不是我们的副本，跳过
        }
    }
    return $killed
}

# ===== 0. 交互式桌面会话检查 =====
if (-not [Environment]::UserInteractive) {
    throw '当前不是交互式会话，UI 自动化需要已登录的桌面。'
}

$stampBefore = Get-RealDataStamp

# ===== 1. 构建 =====
if (-not $SkipBuild) {
    Write-Host '==> 构建 MapBoard.UI ...' -ForegroundColor Cyan
    & dotnet build $uiProject -c Debug --nologo -v:minimal
    if ($LASTEXITCODE -ne 0) {
        throw "MapBoard.UI 构建失败（退出码 $LASTEXITCODE）"
    }
}

if (-not (Test-Path (Join-Path $buildDir 'MapBoard.exe'))) {
    throw "找不到构建输出：$buildDir\MapBoard.exe。先执行 dotnet build MapBoard.UI -c Debug。"
}

# ===== 2. 准备副本 =====
$needsRefresh = $Refresh -or (-not (Test-Path $appExe))
if (-not $needsRefresh) {
    $copyTime = (Get-Item $appExe).LastWriteTimeUtc
    $buildTime = (Get-Item (Join-Path $buildDir 'MapBoard.exe')).LastWriteTimeUtc
    if ($buildTime -gt $copyTime) {
        Write-Host '构建输出比副本新，自动重建副本。' -ForegroundColor Yellow
        $needsRefresh = $true
    }
}

if ($needsRefresh) {
    Write-Host '==> 重建程序副本（约 730 MB，稍慢）...' -ForegroundColor Cyan
    # 子脚本内部有 robocopy，会把 $LASTEXITCODE 留成非 0；这里只看语句是否成功（$?），
    # 真正的失败会以异常或 exit 1 的形式传播。
    & (Join-Path $PSScriptRoot 'prepare-testenv.ps1') -TestRoot $testRoot
    if (-not $?) {
        throw '准备副本失败，见上方输出。'
    }
}
else {
    Write-Host '==> 还原副本数据 ...' -ForegroundColor Cyan
    & (Join-Path $PSScriptRoot 'restore-testdata.ps1') -TestRoot $testRoot
    if (-not $?) {
        throw '还原副本数据失败，见上方输出。'
    }
}

# ===== 3. 跑 UI 用例 =====
Write-Host '==> 运行 UI 自动化用例 ...' -ForegroundColor Cyan
$env:MAPBOARD_UITEST_APP = $appDir

# 还原后副本里不应残留上一轮的隔离/回滚文件（否则用例的“只有一个隔离文件”断言会被污染）
$copyDataDir = Join-Path $appDir 'Data'
$leftoverQuarantine = @(
    Get-ChildItem -LiteralPath $copyDataDir -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -match '\.(corrupt|rollback)-' }
)
if ($leftoverQuarantine.Count -gt 0) {
    Write-Host "副本 Data 下存在未清理的隔离/回滚文件（还原步骤未生效）：" -ForegroundColor Red
    $leftoverQuarantine | ForEach-Object { Write-Host "  $($_.Name)" }
    exit 1
}

$testArguments = @('test', $testProject, '-c', 'Debug', '--nologo')
if ($SkipBuild) {
    $testArguments += '--no-build'
}
if ($Filter) {
    $testArguments += @('--filter', $Filter)
}
else {
    # 冒烟五步（SmokeWorkflowTests）会真的画要素并保存，耗时且改副本数据，
    # 归 scripts/verify-smoke.ps1 单独跑；这里只跑窗口层回归。
    $testArguments += @('--filter', 'FullyQualifiedName!~SmokeWorkflowTests')
}

& dotnet @testArguments
$testExit = $LASTEXITCODE

# ===== 4. 收尾检查 =====
$stampAfter = Get-RealDataStamp
if ($stampBefore -ne $stampAfter) {
    Write-Host '真实数据目录被写入过（不应发生）：' -ForegroundColor Red
    Write-Host "  前：$stampBefore"
    Write-Host "  后：$stampAfter"
    exit 1
}

$leftover = Kill-TestCopyProcesses
if ($leftover.Count -gt 0) {
    Write-Host "已清理残留的副本进程：$($leftover -join ', ')" -ForegroundColor Yellow
}

if ($testExit -ne 0) {
    Write-Host "UI 自动化未通过（退出码 $testExit）" -ForegroundColor Red
    exit $testExit
}

Write-Host 'UI 自动化通过，真实数据目录（整棵树）未被写入。' -ForegroundColor Green
exit 0
