<#
.SYNOPSIS
    安卓原生客户端验收脚本：跑单元测试、构建 debug APK、lint，并打印 APK 信息。

.DESCRIPTION
    A1 起安卓端（Kotlin + Compose）的验收入口。与 verify.ps1 同风格：中文输出、失败即退出 1；
    但不检查 git 干净（那是 verify.ps1 的职责，避免两个脚本口径冲突）。

    默认顺序：:contract/:domain/:data 的 test、:app 的 testDebugUnitTest、assembleDebug、
    :app/:data 的 lintDebug。只影响本进程与子进程的 JAVA_HOME/ANDROID_HOME，不改用户环境变量。

.PARAMETER SkipLint
    跳过 lint（只跑测试与 assembleDebug）。

.PARAMETER IncludeRelease
    追加 assembleRelease（需要 android/local.properties 里的 mapboard.* 签名四项）。

.PARAMETER SkipTests
    只跑 assembleDebug（排障用）。

.EXAMPLE
    .\scripts\verify-android-native.ps1
    .\scripts\verify-android-native.ps1 -SkipLint -SkipTests
#>
[CmdletBinding()]
param(
    [switch]$SkipLint,
    [switch]$IncludeRelease,
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$android = Join-Path $repoRoot 'android'

if (-not (Test-Path $android)) {
    Write-Host "找不到 android 目录：$android" -ForegroundColor Red
    exit 1
}
if (-not (Test-Path (Join-Path $android 'gradlew.bat'))) {
    Write-Host "找不到 android\gradlew.bat：先提交 Gradle wrapper（gradle wrapper --gradle-version 8.14.3）" -ForegroundColor Red
    exit 1
}

# 解析 JDK：环境变量优先，缺省用本机已装的 21
if (-not $env:JAVA_HOME) {
    $env:JAVA_HOME = 'C:\Android\jdk\jdk-21.0.2'
}
if (-not (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    Write-Host "找不到 JDK：$env:JAVA_HOME。请设置 JAVA_HOME，或把 JDK 21 放到默认路径。" -ForegroundColor Red
    exit 1
}

# 解析 Android SDK
if (-not $env:ANDROID_HOME) {
    $env:ANDROID_HOME = 'C:\Android\sdk'
}
if (-not (Test-Path (Join-Path $env:ANDROID_HOME 'platforms\android-36'))) {
    Write-Host "找不到 Android SDK 平台 36：$env:ANDROID_HOME。请设置 ANDROID_HOME。" -ForegroundColor Red
    exit 1
}
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

$tasks = [System.Collections.Generic.List[string]]::new()
if (-not $SkipTests) {
    $tasks.AddRange([string[]]@(':contract:test', ':domain:test', ':data:test', ':app:testDebugUnitTest'))
}
$tasks.Add(':app:assembleDebug')
if (-not $SkipLint) {
    $tasks.AddRange([string[]]@(':app:lintDebug', ':data:lintDebug'))
}
if ($IncludeRelease) {
    $tasks.Add(':app:assembleRelease')
}

Write-Host "JDK：$env:JAVA_HOME" -ForegroundColor Cyan
Write-Host "SDK：$env:ANDROID_HOME" -ForegroundColor Cyan
Write-Host ("任务：" + ($tasks -join ' ')) -ForegroundColor Cyan

$stopwatch = [System.Diagnostics.Stopwatch]::StartNew()
Push-Location $android
try {
    # Gradle 往 stderr 写警告（例如 SDK XML 版本提示）；Windows PowerShell 5.1 在 EAP=Stop 下
    # 会把重定向后的 stderr 当成 NativeCommandError 终止脚本，所以这里临时降级。
    $previousErrorAction = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    $output = & .\gradlew.bat --no-daemon --console=plain @tasks 2>&1
    $exitCode = $LASTEXITCODE
    $ErrorActionPreference = $previousErrorAction
}
finally {
    Pop-Location
}
$stopwatch.Stop()

if ($exitCode -ne 0) {
    $tail = $output | Select-Object -Last 40
    Write-Host "构建失败，退出码 $exitCode。最后 40 行：" -ForegroundColor Red
    $tail | ForEach-Object { Write-Host $_ }
    exit 1
}

$apk = Join-Path $android 'app\build\outputs\apk\debug\app-debug.apk'
if (-not (Test-Path $apk)) {
    Write-Host "构建成功但找不到 APK：$apk" -ForegroundColor Red
    exit 1
}
$apkInfo = Get-Item $apk
Write-Host ("APK：{0}（{1:N1} MB）" -f $apkInfo.FullName, ($apkInfo.Length / 1MB)) -ForegroundColor Green

$aapt = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\aapt2.exe'
if (Test-Path $aapt) {
    & $aapt dump badging $apk 2>$null |
        Select-String 'package: name=|sdkVersion|targetSdkVersion' |
        ForEach-Object { Write-Host $_.Line }
}

Write-Host ("总耗时：{0:N1} 秒" -f $stopwatch.Elapsed.TotalSeconds) -ForegroundColor Green
exit 0
