<#
.SYNOPSIS
    发布安卓 APK（Release，android-arm64）。

.DESCRIPTION
    前置条件：.NET 10 SDK + maui-android 工作负载 + Android SDK + JDK。
    Android SDK / JDK 由 scripts\install-android-deps.ps1 安装并写入用户环境变量。
    本脚本只做前置检查与发布，不自动装环境（装环境涉及数 GB 下载，要单独确认）。
#>
$ErrorActionPreference = 'Stop'

function Test-AndroidEnvironment {
    $workloads = & dotnet workload list 2>&1 | Out-String
    if ($workloads -notmatch 'maui-android') {
        throw '缺少 maui-android 工作负载。先执行：dotnet workload install maui-android（实测不需要提权）'
    }

    foreach ($name in 'ANDROID_HOME', 'JAVA_HOME') {
        $value = [Environment]::GetEnvironmentVariable($name)
        if ([string]::IsNullOrWhiteSpace($value)) {
            throw "环境变量 $name 未设置。先执行：scripts\install-android-deps.ps1"
        }
        if (-not (Test-Path $value)) {
            throw "环境变量 $name 指向的目录不存在：$value"
        }
    }
}

Test-AndroidEnvironment

dotnet publish MapBoard.MAUI -f net10.0-android -r android-arm64 -c Release -p:AndroidKeyStore=true
if ($LASTEXITCODE -ne 0) {
    throw "发布失败（退出码 $LASTEXITCODE）"
}

Invoke-Item MapBoard.MAUI\bin\Release\net10.0-android\android-arm64\publish
pause
