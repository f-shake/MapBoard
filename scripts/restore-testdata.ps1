<#
.SYNOPSIS
    把手测副本的数据还原到种子状态（只动副本，不碰真实数据目录）。

.DESCRIPTION
    重置副本的 config.json / Data / Backup 三处，其余（程序文件、日志）保留。
    由 prepare-testenv.ps1 调用，也可以单独跑来“把副本恢复到干净起点”。

.PARAMETER TestRoot
    副本根目录，默认 C:\Running\MapBoard-test。
#>
[CmdletBinding()]
param(
    [string]$TestRoot = 'C:\Running\MapBoard-test'
)

$ErrorActionPreference = 'Stop'

$appDir = Join-Path $TestRoot 'app'
$seedDir = Join-Path $TestRoot 'seed'

if ($TestRoot -match 'LocalAppData') {
    throw "拒绝操作真实数据目录：$TestRoot"
}
if (-not (Test-Path (Join-Path $appDir 'CONFIG_HERE'))) {
    throw "副本缺少 CONFIG_HERE：$appDir。请先运行 prepare-testenv.ps1，禁止在非便携副本上启动程序。"
}
if (-not (Test-Path $seedDir)) {
    throw "找不到种子目录：$seedDir。请先运行 prepare-testenv.ps1。"
}

foreach ($item in @('config.json', 'Data', 'Backup')) {
    $dst = Join-Path $appDir $item
    $src = Join-Path $seedDir $item
    if (Test-Path $dst) {
        Remove-Item -Path $dst -Recurse -Force
    }
    if (Test-Path $src) {
        Copy-Item -Path $src -Destination $appDir -Recurse -Force
    }
}

Write-Host "已还原副本数据：$appDir" -ForegroundColor Green
