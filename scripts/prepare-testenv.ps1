<#
.SYNOPSIS
    准备仓库外的手测/测量副本环境（B0 起手测只允许在副本上跑）。

.DESCRIPTION
    把构建输出整体复制到仓库外的副本目录，写入 CONFIG_HERE 让程序走便携模式，
    再调用 restore-testdata.ps1 放入种子数据。真实 %LocalAppData%\MapBoard 只读不写。

    为什么必须整目录复制：App.xaml.cs 启动时无条件把 CWD 设为 exe 所在目录，
    便携路径（FolderPaths）相对 exe 目录解析，-WorkingDirectory 参数无效；
    副本缺 CONFIG_HERE 会退化成写真实数据目录。

.PARAMETER TestRoot
    副本根目录，默认 C:\Running\MapBoard-test。

.PARAMETER RealDataPath
    真实数据目录，默认 %LocalAppData%\MapBoard。只从这里读种子数据。

.PARAMETER SkipBuildCheck
    跳过"构建输出存在"的检查（仅用于排查脚本本身）。
#>
[CmdletBinding()]
param(
    [string]$TestRoot = 'C:\Running\MapBoard-test',
    [string]$RealDataPath = (Join-Path $env:LOCALAPPDATA 'MapBoard'),
    [switch]$SkipBuildCheck
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$buildDir = Join-Path $repoRoot 'Generation\Debug'
$appDir = Join-Path $TestRoot 'app'
$seedDir = Join-Path $TestRoot 'seed'

if ($TestRoot -match 'LocalAppData' -or $TestRoot -eq $RealDataPath) {
    throw "副本目录不能是真实数据目录：$TestRoot"
}

if (-not $SkipBuildCheck) {
    $exe = Join-Path $buildDir 'MapBoard.exe'
    if (-not (Test-Path $exe)) {
        throw "找不到构建输出：$exe。先执行 dotnet build MapBoard.UI -c Debug。"
    }
}

if (-not (Test-Path $seedDir)) {
    if (-not (Test-Path $RealDataPath)) {
        throw "既没有种子目录 $seedDir，也没有真实数据目录 $RealDataPath。"
    }
    Write-Host "首次准备：从真实数据目录复制种子（只读源）：$RealDataPath" -ForegroundColor Cyan
    New-Item -ItemType Directory -Path $seedDir -Force | Out-Null
    foreach ($item in @('config.json', 'Data', 'Backup')) {
        $src = Join-Path $RealDataPath $item
        if (Test-Path $src) {
            Copy-Item -Path $src -Destination $seedDir -Recurse -Force
        }
        else {
            Write-Host "  种子中缺少 $item（跳过）" -ForegroundColor DarkGray
        }
    }
}
else {
    Write-Host "复用已有种子：$seedDir" -ForegroundColor DarkGray
}

# 记录真实目录时间戳，收尾时校验没有被写过
$guardPaths = @(
    (Join-Path $RealDataPath 'config.json'),
    (Join-Path $RealDataPath 'Data\layers.geodatabase')
)
$guardBefore = @{}
foreach ($p in $guardPaths) {
    $guardBefore[$p] = if (Test-Path $p) { (Get-Item $p).LastWriteTimeUtc.Ticks } else { -1 }
}

Write-Host "重建副本：$appDir" -ForegroundColor Cyan
if (Test-Path $appDir) {
    Remove-Item -Path $appDir -Recurse -Force
}
New-Item -ItemType Directory -Path $appDir -Force | Out-Null
& robocopy $buildDir $appDir /E /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) {
    throw "复制构建输出失败，robocopy 退出码 $LASTEXITCODE"
}

# 便携模式开关：程序看到它就把数据目录设为 exe 所在目录
Set-Content -Path (Join-Path $appDir 'CONFIG_HERE') -Value '' -Encoding ascii

& (Join-Path $PSScriptRoot 'restore-testdata.ps1') -TestRoot $TestRoot

$guardChanged = @()
foreach ($p in $guardPaths) {
    $now = if (Test-Path $p) { (Get-Item $p).LastWriteTimeUtc.Ticks } else { -1 }
    if ($now -ne $guardBefore[$p]) { $guardChanged += $p }
}
if ($guardChanged.Count -gt 0) {
    Write-Host '真实数据目录被写入过（不应发生）：' -ForegroundColor Red
    $guardChanged | ForEach-Object { Write-Host "  $_" }
    exit 1
}

$exePath = Join-Path $appDir 'MapBoard.exe'
Write-Host ''
Write-Host '副本就绪。启动方式：' -ForegroundColor Green
Write-Host "  1) 确认 CWD 正确：先 cd $appDir"
Write-Host "  2) 直接运行 $exePath"
Write-Host '  3) 日志开头应出现“程序目录/当前目录”均指向副本'
Write-Host '  真实数据目录时间戳未变化。'
