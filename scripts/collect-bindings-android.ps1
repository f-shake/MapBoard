<#
.SYNOPSIS
    采集安卓端 XAML 绑定失败汇总，并断言本仓（ours）计数为 0。

.DESCRIPTION
    B10 建立口径：MAUI 的绑定失败只从 BindingDiagnostics.BindingFailed 事件出来，并且受
    Microsoft.Maui.RuntimeFeature.EnableDiagnostics 开关保护（默认关闭）。所以验证构建必须带
    -p:EnableDiagnostics=true，否则采集器会写 diagnostics=off，本脚本直接判失败（防止假通过）。

    脚本只负责“清 logcat → 启动 → 读取汇总”。核心流程（面板、弹窗、图层、轨迹）需要人工操作；
    操作后可以再跑一次 -SkipLaunch 读取最新的 sleep 汇总，脚本会检查所有出现过的汇总段，
    任何一段 ours > 0 都判失败。

.PARAMETER Package
    应用包名。默认自动从 `pm list packages` 里找含 mapboard 的包；同时存在 debug 与 release 时优先 debug。

.PARAMETER TimeoutSeconds
    等待第一段启动汇总的秒数，默认 60。

.PARAMETER SkipLaunch
    不重启应用，只读取当前 logcat 里已经出现的汇总。

.PARAMETER AdbPath
    指定 adb；默认从 ANDROID_HOME\platform-tools 或 C:\Android\sdk\platform-tools 查找。
#>
[CmdletBinding()]
param(
    [string]$Package,
    [int]$TimeoutSeconds = 60,
    [switch]$SkipLaunch,
    [string]$AdbPath
)

$ErrorActionPreference = 'Stop'

function Find-Adb {
    if ($AdbPath) {
        if (-not (Test-Path -LiteralPath $AdbPath)) { throw "adb 不存在：$AdbPath" }
        return (Resolve-Path -LiteralPath $AdbPath).Path
    }

    $candidates = @()
    if ($env:ANDROID_HOME) { $candidates += Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe' }
    $candidates += 'C:\Android\sdk\platform-tools\adb.exe'
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    throw '找不到 adb。请设置 ANDROID_HOME 或用 -AdbPath 指定。'
}

function Resolve-Package([string]$adb, [string]$requested) {
    if ($requested) { return $requested }

    $installed = & $adb shell pm list packages 2>$null |
        ForEach-Object { $_.ToString().Trim() -replace '^package:', '' } |
        Where-Object { $_ -match 'mapboard' }

    if (-not $installed) {
        throw '设备上找不到含 mapboard 的已安装包。请先安装 Debug/Release APK，或用 -Package 指定。'
    }

    $debug = @($installed | Where-Object { $_ -match '\.debug$' })
    if ($debug.Count -gt 0) { return $debug[0] }
    return @($installed)[0]
}

$adb = Find-Adb
$devices = & $adb devices
$online = @($devices | Select-Object -Skip 1 | Where-Object { $_ -match '\tdevice$' })
if ($online.Count -eq 0) {
    throw '没有已连接的安卓设备。请先插上真机并打开 USB 调试（adb devices 里应出现 device）。'
}

$Package = Resolve-Package $adb $Package
Write-Host ("设备：" + ($online -join '；'))
Write-Host ("包名：" + $Package)

if (-not $SkipLaunch) {
    Write-Host '清空 logcat 并启动应用…'
    & $adb logcat -c | Out-Null
    & $adb shell monkey -p $Package -c android.intent.category.LAUNCHER 1 | Out-Null
}

$deadline = (Get-Date).AddSeconds($TimeoutSeconds)
$summaries = @()
while ((Get-Date) -lt $deadline) {
    Start-Sleep -Seconds 2
    $log = & $adb logcat -d -s MapBoardBindingDiag:I 2>&1
    $summaries = @($log | Select-String -Pattern 'BINDING_SCOPE (\w+) ours=(\d+) external=(\d+) unknown=(\d+)')
    if ($summaries.Count -gt 0) { break }
}

$allLog = & $adb logcat -d -s MapBoardBindingDiag:I 2>&1
$offLine = $allLog | Select-String -Pattern 'diagnostics=off' | Select-Object -Last 1
if ($offLine) {
    Write-Host ''
    Write-Host '诊断开关未开启：本次没有采集到任何绑定失败，结果无效。' -ForegroundColor Red
    Write-Host '请用带诊断的构建重装：' -ForegroundColor Yellow
    Write-Host '  dotnet build MapBoard.MAUI -f net10.0-android -c Debug -p:EnableDiagnostics=true -p:AndroidFastDeploymentType=None -p:EmbedAssembliesIntoApk=true' -ForegroundColor Yellow
    exit 2
}

if ($summaries.Count -eq 0) {
    Write-Host ''
    Write-Host ("等待 {0} 秒仍未看到任何 BINDING_SCOPE 汇总。" -f $TimeoutSeconds) -ForegroundColor Red
    Write-Host '可能原因：应用没启动、包名不对、诊断未开、或启动尚未完成。可加 -TimeoutSeconds 重试。' -ForegroundColor Yellow
    exit 3
}

$ours = 0
$scopes = @{}
foreach ($line in $summaries) {
    $match = [regex]::Match($line.Line, 'BINDING_SCOPE (\w+) ours=(\d+) external=(\d+) unknown=(\d+)')
    $scope = $match.Groups[1].Value
    $scopes[$scope] = $line.Line
    $ours = [Math]::Max($ours, [int]$match.Groups[2].Value)
}

Write-Host ''
foreach ($scope in $scopes.Keys | Sort-Object) {
    Write-Host ("[{0}] {1}" -f $scope, $scopes[$scope])
}

if (-not $scopes.ContainsKey('sleep')) {
    Write-Host ''
    Write-Host '提示：还没有 sleep 汇总。核心流程（面板/弹窗/图层/轨迹）操作后请把应用切后台，再跑一次 -SkipLaunch。' -ForegroundColor Yellow
}

# 明细只作人工复核；Debug 包可以用 run-as 读私有目录
try {
    $details = & $adb shell run-as $Package cat files/Logs/binding-errors.log 2>&1
    if ($LASTEXITCODE -eq 0 -and $details) {
        Write-Host ''
        Write-Host '明细（files/Logs/binding-errors.log）：'
        $details | Select-Object -Last 40 | ForEach-Object { Write-Host "  $_" }
    }
}
catch {
    Write-Host '（未能通过 run-as 读取明细，可能是 Release 包或应用未调试）' -ForegroundColor Yellow
}

if ($ours -ne 0) {
    Write-Host ''
    Write-Host ("未通过：本仓绑定失败 {0} 条，应为 0。" -f $ours) -ForegroundColor Red
    exit 1
}

Write-Host ''
Write-Host '通过：本仓绑定失败 0 条（第三方计数单列，不参与判定）。' -ForegroundColor Green
exit 0
