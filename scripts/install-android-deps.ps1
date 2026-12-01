<#
.SYNOPSIS
    安装并校验 .NET 10 MAUI 安卓工具链：maui-android 工作负载 + Android SDK + JDK。

.DESCRIPTION
    B1 建立的环境入口（见 docs/refactor/2026-12-B1-plan.md §2.2）。本机实测有两处与官方文档不同：

    1) maui-android 工作负载：`dotnet workload install maui-android`，安装由 MSI 完成，实测**不需要提权、不弹 UAC**
       （若真的报拒绝访问，说明需要提权：停下来找人确认，不要自己提权）。

    2) Android SDK / JDK：官方的 `-t:InstallAndroidDependencies` 在本机**不可用**——
       它下载走 Google 仓库，而本机 .NET 的 TLS 握手到 dl.google.com 会失败（XAIAD7000）。
       所以这里改成“用 curl 直连下载官方 zip，再按 SDK 目录结构解压”：
         - cmdline-tools / platform-tools / platforms;android-36 / build-tools;36.0.0 来自 dl.google.com
         - JDK 21 来自华为云镜像（dl.google.com 上本来也没有 JDK）
       版本号与下载地址集中在本脚本顶部的变量里，升级时改这里。

    装完把 ANDROID_HOME / JAVA_HOME 写入“用户”环境变量（不需要管理员）。

.PARAMETER SdkRoot
    Android SDK 安装目录，默认 C:\Android\sdk。

.PARAMETER JdkRoot
    JDK 安装目录，默认 C:\Android\jdk。

.PARAMETER PackageRoot
    下载缓存目录，默认 C:\Running\android-sdk-dl。

.PARAMETER Force
    即使已装好也重新下载解压。

.PARAMETER SkipBuildCheck
    跳过安装后的构建校验。
#>
[CmdletBinding()]
param(
    [string]$SdkRoot = 'C:\Android\sdk',
    [string]$JdkRoot = 'C:\Android\jdk',
    [string]$PackageRoot = 'C:\Running\android-sdk-dl',
    [switch]$Force,
    [switch]$SkipBuildCheck
)

$ErrorActionPreference = 'Stop'

# ---- 版本与下载地址（升级时改这里）----
$AndroidRepository = 'https://dl.google.com/android/repository/'
$Packages = @(
    @{ Name = 'cmdline-tools'; Zip = 'commandlinetools-win-16111833_latest.zip'; Target = 'cmdline-tools\latest'; Inner = 'cmdline-tools' },
    @{ Name = 'platform-tools'; Zip = 'platform-tools_r37.0.3-win.zip'; Target = 'platform-tools'; Inner = 'platform-tools' },
    @{ Name = 'platforms/android-36'; Zip = 'platform-36_r02.zip'; Target = 'platforms\android-36'; Inner = 'android-36' },
    @{ Name = 'build-tools/36.0.0'; Zip = 'build-tools_r36_windows.zip'; Target = 'build-tools\36.0.0'; Inner = 'android-16' }
)
$JdkUrl = 'https://mirrors.huaweicloud.com/openjdk/21.0.2/openjdk-21.0.2_windows-x64_bin.zip'

$repoRoot = Split-Path -Parent $PSScriptRoot
$mauiProject = Join-Path $repoRoot 'MapBoard.MAUI\MapBoard.MAUI.csproj'

function Download-File {
    param([string]$Url, [string]$Destination)
    if ((Test-Path $Destination) -and -not $Force) {
        Write-Host ("已存在，跳过下载：" + $Destination) -ForegroundColor DarkGray
        return
    }

    New-Item -ItemType Directory -Path (Split-Path -Parent $Destination) -Force | Out-Null
    Write-Host ("下载 " + $Url) -ForegroundColor Cyan
    & curl.exe -s -L --retry 3 --max-time 1800 -C - -o $Destination $Url
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path $Destination)) {
        throw "下载失败：$Url"
    }
    $size = [math]::Round((Get-Item $Destination).Length / 1MB, 1)
    Write-Host ("  -> " + $size + " MB")
}

function Test-SdkReady {
    return (Test-Path (Join-Path $SdkRoot 'platform-tools\adb.exe')) `
        -and (Test-Path (Join-Path $SdkRoot 'platforms\android-36\android.jar')) `
        -and (Test-Path (Join-Path $SdkRoot 'build-tools\36.0.0\aapt2.exe'))
}

# ---- 1. 工作负载 ----
$workloads = & dotnet workload list 2>&1 | Out-String
if ($workloads -match 'maui-android') {
    Write-Host 'maui-android 工作负载：已安装' -ForegroundColor Green
}
else {
    Write-Host '安装 maui-android 工作负载（MSI 自动完成，实测不需要提权；下载约数 GB）...' -ForegroundColor Yellow
    & dotnet workload install maui-android
    if ($LASTEXITCODE -ne 0) {
        throw "工作负载安装失败（退出码 $LASTEXITCODE）。若提示拒绝访问，说明需要提权：先与人确认。"
    }
}

# ---- 2. Android SDK ----
if ((Test-SdkReady) -and -not $Force) {
    Write-Host ("Android SDK：已就绪（" + $SdkRoot + "）") -ForegroundColor Green
}
else {
    New-Item -ItemType Directory -Path $PackageRoot -Force | Out-Null
    foreach ($package in $Packages) {
        $zipPath = Join-Path $PackageRoot ($package.Name.Replace('/', '-') + '.zip')
        Download-File -Url ($AndroidRepository + $package.Zip) -Destination $zipPath

        $extractRoot = Join-Path $PackageRoot ('extract-' + $package.Name.Replace('/', '-'))
        if (Test-Path $extractRoot) { Remove-Item $extractRoot -Recurse -Force }
        New-Item -ItemType Directory -Path $extractRoot -Force | Out-Null
        Write-Host ("解压 " + (Split-Path -Leaf $zipPath) + " ...") -ForegroundColor Cyan
        & tar.exe -xf $zipPath -C $extractRoot
        if ($LASTEXITCODE -ne 0) { throw "解压失败：$zipPath" }

        $inner = Join-Path $extractRoot $package.Inner
        if (-not (Test-Path $inner)) { throw "压缩包里没有预期目录 $($package.Inner)：$zipPath" }

        $target = Join-Path $SdkRoot $package.Target
        if (Test-Path $target) { Remove-Item $target -Recurse -Force }
        New-Item -ItemType Directory -Path (Split-Path -Parent $target) -Force | Out-Null
        Move-Item -Path $inner -Destination $target -Force
    }

    if (-not (Test-SdkReady)) { throw "Android SDK 解压后仍不完整，检查 $SdkRoot" }
    Write-Host ("Android SDK：安装完成（" + $SdkRoot + "）") -ForegroundColor Green
}

# ---- 3. JDK ----
$javaExe = Get-ChildItem $JdkRoot -Recurse -Filter java.exe -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $javaExe -or $Force) {
    New-Item -ItemType Directory -Path $JdkRoot -Force | Out-Null
    $jdkZip = Join-Path $PackageRoot 'jdk21.zip'
    Download-File -Url $JdkUrl -Destination $jdkZip
    Write-Host '解压 JDK ...' -ForegroundColor Cyan
    Get-ChildItem $JdkRoot -Force | Remove-Item -Recurse -Force
    & tar.exe -xf $jdkZip -C $JdkRoot
    if ($LASTEXITCODE -ne 0) { throw "JDK 解压失败：$jdkZip" }

    $javaExe = Get-ChildItem $JdkRoot -Recurse -Filter java.exe -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $javaExe) { throw "JDK 解压后找不到 java.exe" }
}

# JAVA_HOME 要指向包含 bin\java.exe 的那一层
$javaHome = Split-Path -Parent (Split-Path -Parent $javaExe.FullName)
Write-Host ("JDK：" + $javaHome) -ForegroundColor Green

# ---- 4. 用户环境变量 ----
foreach ($pair in @(@('ANDROID_HOME', $SdkRoot), @('JAVA_HOME', $javaHome))) {
    $name = $pair[0]
    $value = $pair[1]
    $current = [Environment]::GetEnvironmentVariable($name)
    if ($current -eq $value) {
        Write-Host ("{0}={1}：已是目标值" -f $name, $value) -ForegroundColor Green
    }
    else {
        [Environment]::SetEnvironmentVariable($name, $value, 'User')
        Write-Host ("{0} 已写入用户环境变量：{1}" -f $name, $value) -ForegroundColor Green
    }
    [Environment]::SetEnvironmentVariable($name, $value)
}

# ---- 5. 构建校验 ----
if (-not $SkipBuildCheck) {
    Write-Host '构建校验：dotnet build MapBoard.MAUI -f net10.0-android -c Debug ...' -ForegroundColor Cyan
    & dotnet build $mauiProject -f net10.0-android -c Debug --nologo -v:minimal
    if ($LASTEXITCODE -ne 0) {
        throw "安卓构建失败（退出码 $LASTEXITCODE）。"
    }
}

Write-Host ''
Write-Host '安卓工具链就绪。' -ForegroundColor Green
Write-Host ("  ANDROID_HOME = " + $SdkRoot)
Write-Host ("  JAVA_HOME    = " + $javaHome)
exit 0
