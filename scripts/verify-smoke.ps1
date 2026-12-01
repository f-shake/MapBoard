<#
.SYNOPSIS
    冒烟五步自动化：加载工程 → 地图交互 → 编辑 → 保存 → 重开。

.DESCRIPTION
    B1 的 R5 载体（见 docs/refactor/2026-12-B1-plan.md §2.11，Q7-C）。
    执行体是 MapBoard.UiTests 里的 SmokeWorkflowTests（复用 AppSession/TestData 基建），
    本脚本只做“准备副本 → 跑用例 → 校验截图与产物 → 清理”。

    证据口径（诚实边界）：
    - 硬证据：图层树节点数、保存后 layers.geodatabase 修改时间变化、重开后节点数一致、进程正常退出；
    - 弱证据：截图（地图渲染是 ArcGIS 原生渲染，UIA 看不到内容，只能人工看截图）。
    截图落在副本根目录的 smoke-shots\。

.PARAMETER TestRoot
    副本根目录，默认 C:\Running\MapBoard-test。

.PARAMETER Filter
    传给 dotnet test 的用例过滤条件，默认只跑冒烟用例。
#>
[CmdletBinding()]
param(
    [string]$TestRoot = 'C:\Running\MapBoard-test',
    [string]$Filter = 'FullyQualifiedName~SmokeWorkflowTests'
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$appDir = Join-Path $TestRoot 'app'
$exePath = Join-Path $appDir 'MapBoard.exe'
$shotsDir = Join-Path $TestRoot 'smoke-shots'
$realDataPath = Join-Path $env:LOCALAPPDATA 'MapBoard'
$uiTestsProject = Join-Path $repoRoot 'MapBoard.UiTests\MapBoard.UiTests.csproj'

if (-not (Test-Path $exePath)) {
    throw "副本不存在：$exePath。先跑 scripts\prepare-testenv.ps1。"
}

# 副本必须是“当前构建产物”：否则改完产品代码只跑冒烟会拿旧二进制给出假通过。
# 判据与 collect-bindings.ps1 一致——构建输出比副本新就重建副本。
$builtExe = Join-Path $repoRoot 'Generation\Debug\MapBoard.exe'
$needRefresh = -not (Test-Path (Join-Path $appDir 'CONFIG_HERE'))
if (-not $needRefresh -and (Test-Path $builtExe)) {
    $needRefresh = (Get-Item $builtExe).LastWriteTimeUtc -gt (Get-Item $exePath).LastWriteTimeUtc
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

function Get-CopySignature {
    $db = Join-Path $appDir 'Data\layers.geodatabase'
    if (Test-Path $db) {
        return ((Get-Item $db).Length.ToString() + '|' + (Get-Item $db).LastWriteTimeUtc.Ticks)
    }
    return 'missing'
}

# 交互式桌面检查：UIA 在锁屏/断连时不可靠
if ([Environment]::UserInteractive) {
    Write-Host '交互式会话：可用'
}
else {
    throw '当前不是交互式桌面会话，UI 自动化不可用。'
}

$stampBefore = Get-RealDataStamp
$copyBefore = Get-CopySignature

Write-Host '==> 构建 UiTests ...' -ForegroundColor Cyan
& dotnet build $uiTestsProject -c Debug --nologo -v:minimal
if ($LASTEXITCODE -ne 0) {
    throw "MapBoard.UiTests 构建失败（退出码 $LASTEXITCODE）"
}

Write-Host '==> 运行冒烟五步 ...' -ForegroundColor Cyan
$env:MAPBOARD_UITEST_APP = $appDir
$env:MAPBOARD_UITEST_SHOTS = $shotsDir
& dotnet test $uiTestsProject --no-build -c Debug --nologo --filter $Filter
$testExit = $LASTEXITCODE
Remove-Item Env:\MAPBOARD_UITEST_SHOTS -ErrorAction SilentlyContinue

# 清理副本进程（只按副本 exe 全路径，不误杀用户自己开的画板）
foreach ($p in Get-Process -Name MapBoard -ErrorAction SilentlyContinue) {
    try {
        if ($p.MainModule -and [string]::Equals([System.IO.Path]::GetFullPath($p.MainModule.FileName), [System.IO.Path]::GetFullPath($exePath), [StringComparison]::OrdinalIgnoreCase)) {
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

$shots = @()
if (Test-Path $shotsDir) {
    $shots = @(Get-ChildItem $shotsDir -Filter '*.png' | Sort-Object Name)
}

Write-Host ''
Write-Host '====== 冒烟证据 ======' -ForegroundColor Yellow
Write-Host ("截图 " + $shots.Count + " 张：" + (($shots | ForEach-Object { $_.Name }) -join ', '))
Write-Host ("副本数据库：" + $copyBefore + " → " + (Get-CopySignature))

$stampAfter = Get-RealDataStamp
if ($stampBefore -ne $stampAfter) {
    Write-Host '真实数据目录被写入，冒烟失败。' -ForegroundColor Red
    exit 1
}

if ($testExit -ne 0) {
    Write-Host "冒烟用例如下失败（退出码 $testExit）。" -ForegroundColor Red
    exit 1
}

if ($shots.Count -lt 3) {
    Write-Host "截图不足（$($shots.Count) 张），无法作为证据。失败。" -ForegroundColor Red
    exit 1
}

Write-Host '冒烟五步通过（硬证据 + 截图证据齐备）。' -ForegroundColor Green
exit 0
