<#
.SYNOPSIS
    MapBoard 验收脚本：逐个构建仓库内可构建工程、对比警告数基线、检查工作区干净。

.DESCRIPTION
    B0 起本脚本是验收/闸门判定的唯一入口（见 docs/refactor/2026-12-refactor-plan.md §3.6）。
    - 自动发现仓库内所有可构建的 .csproj，不手工维护阶段清单；不存在的工程自然不会被发现。
    - 每个工程单独 `dotnet build -c Debug`；不直接构建 地图画板.sln（历史原因是含 wapproj 时本机缺 19041 平台工具，该工程已于 B12 删除，但按工程单独构建仍更易定位失败）。
    - MapBoard.MAUI 在缺 maui-android workload 时默认跳过并列入报告；-IncludeAndroid 强制包含。
    - MapBoard.MAUI 只构建 net10.0-android 单目标：工程在 Windows 上会自动追加
      net10.0-windows10.0.22621.0，那个目标需要 maui-windows 工作负载，本轮不装（只做安卓）。
    - -SkipAndroid 用于本机安卓环境临时不可用时主动跳过（报告里单列，不算通过）。
    - 警告数基线保存在 scripts/verify-baseline.json；有意变更时用 -UpdateBaseline 重写。

.PARAMETER UpdateBaseline
    把本次各工程警告数写回基线文件（首次运行或有意的警告增减时使用）。

.PARAMETER IncludeAndroid
    强制构建 MapBoard.MAUI（装了 maui-android workload 后默认就会包含）。

.PARAMETER SkipAndroid
    跳过 MapBoard.MAUI 构建（安卓环境临时不可用时用；报告中标为主动跳过，不计入通过）。

.PARAMETER AllowWarnings
    警告数超过基线只报告不判失败（排查用，不作验收依据）。

.PARAMETER SkipGitCheck
    跳过工作区干净检查（开发中自测用）。

.PARAMETER IncludeUi
    构建通过后追加运行 UI 自动化冒烟（scripts/verify-ui.ps1，约 1 分钟，
    需要已登录未锁屏的桌面会话）。默认不跑：它要起 GUI，不适合每次构建都跑。
#>
[CmdletBinding()]
param(
    [switch]$UpdateBaseline,
    [switch]$IncludeAndroid,
    [switch]$SkipAndroid,
    [switch]$AllowWarnings,
    [switch]$SkipGitCheck,
    [switch]$IncludeUi
)

$ErrorActionPreference = 'Stop'
$env:DOTNET_CLI_UI_LANGUAGE = 'en'   # 解析 "N Warning(s)" 依赖英文输出

$repoRoot = Split-Path -Parent $PSScriptRoot
$baselinePath = Join-Path $PSScriptRoot 'verify-baseline.json'
$configuration = 'Debug'

function Get-RepoProjects {
    Get-ChildItem -Path $repoRoot -Filter '*.csproj' -Recurse -File |
        Where-Object {
            $_.FullName -notmatch '\\(bin|obj)\\' -and
            $_.FullName -notmatch '\\Generation\\'
        } |
        Sort-Object FullName
}

function Test-MauiWorkload {
    $list = & dotnet workload list 2>&1 | Out-String
    return $list -match 'maui-android'
}

function Get-ProjectWarnings {
    # 只统计“属于本工程”的编译器/MSBuild 警告行：
    # - 不数依赖工程的警告（构建依赖时会被重复输出，且随增量状态变化）
    # - 不数 NU*（依赖漏洞告警只在真正执行还原时出现，换台机器/换缓存就会漂）
    # 这样得到的是“上限值”，增量构建时自然只会更少，不会误报超标。
    param([string]$Output, [string]$ProjectDirectory)

    $normalizedDirectory = [System.IO.Path]::GetFullPath($ProjectDirectory).TrimEnd('\') + '\'
    $count = 0
    foreach ($line in ($Output -split "`r?`n")) {
        $index = $line.IndexOf(': warning ')
        if ($index -lt 0) {
            continue
        }
        $left = $line.Substring(0, $index)
        $code = ($line.Substring($index + ': warning '.Length) -split ':')[0].Trim()
        if ($code -like 'NU*') {
            continue
        }
        $file = ($left -replace '\(\d+,\d+\)$', '').Trim()
        if ([string]::IsNullOrWhiteSpace($file)) {
            continue
        }
        try {
            $fullPath = [System.IO.Path]::GetFullPath($file)
        }
        catch {
            continue
        }
        if ($fullPath.StartsWith($normalizedDirectory, [System.StringComparison]::OrdinalIgnoreCase)) {
            $count++
        }
    }
    return $count
}

function Invoke-ProjectBuild {
    param([System.IO.FileInfo]$Project, [string]$Framework)

    # --no-incremental 强制真正重新编译：否则工程“已是最新”时不产生任何警告行，
    # 基线会被记成 0，之后任何一次真实编译都会误判为“警告超标”。
    $buildArgs = @('build', $Project.FullName, '-c', $configuration, '--nologo', '-v:minimal', '--no-incremental')
    if ($Framework) {
        $buildArgs += @('-f', $Framework)
    }
    $output = & dotnet @buildArgs 2>&1 | Out-String
    $exitCode = $LASTEXITCODE
    $warnings = Get-ProjectWarnings -Output $output -ProjectDirectory $Project.DirectoryName
    $errorMatch = [regex]::Match($output, '(\d+)\s+Error\(s\)')
    $errors = if ($errorMatch.Success) { [int]$errorMatch.Groups[1].Value } else { 0 }

    return [pscustomobject]@{
        Name     = $Project.BaseName
        ExitCode = $exitCode
        Errors   = $errors
        Warnings = $warnings
        Output   = $output
    }
}

$projects = @(Get-RepoProjects)
if ($projects.Count -eq 0) {
    Write-Error "仓库内没有发现任何 .csproj：$repoRoot"
}

$mauiAvailable = Test-MauiWorkload
$baseline = $null
if (Test-Path $baselinePath) {
    # 显式按 UTF-8 读取：PowerShell 5.1 的 Get-Content 默认按系统代码页（GBK）解码，
    # 基线若由 PowerShell 7 写入（无 BOM）会读成乱码并让 ConvertFrom-Json 抛 ArgumentException
    $baseline = Get-Content -Raw -Encoding UTF8 -Path $baselinePath | ConvertFrom-Json
}

$results = New-Object System.Collections.Generic.List[object]

foreach ($project in $projects) {
    $name = $project.BaseName
    $isAndroid = $project.FullName -match '\\MapBoard\.MAUI\\'

    if ($isAndroid -and $SkipAndroid) {
        $results.Add([pscustomobject]@{
            Name     = $name
            Status   = '跳过（-SkipAndroid）'
            ExitCode = $null
            Warnings = $null
            Delta    = $null
            Detail   = '安卓环境临时不可用时主动跳过，不算通过'
        })
        continue
    }

    if ($isAndroid -and -not $IncludeAndroid -and -not $mauiAvailable) {
        $results.Add([pscustomobject]@{
            Name     = $name
            Status   = '跳过（缺 maui-android workload）'
            ExitCode = $null
            Warnings = $null
            Delta    = $null
            Detail   = '装好 workload 后自动包含；或用 -IncludeAndroid 强制'
        })
        continue
    }

    Write-Host "==> 构建 $name ..." -ForegroundColor Cyan
    # MAUI 只构建安卓单目标：工程会自动追加 net10.0-windows 目标，那需要 maui-windows
    $framework = if ($isAndroid) { 'net10.0-android' } else { $null }
    $build = Invoke-ProjectBuild -Project $project -Framework $framework

    $baselineWarnings = $null
    if ($baseline -and $baseline.projects.PSObject.Properties.Name -contains $name) {
        $baselineWarnings = [int]$baseline.projects.$name
    }
    $delta = if ($null -ne $baselineWarnings) { $build.Warnings - $baselineWarnings } else { $null }

    $status = '通过'
    $detail = ''
    if ($build.ExitCode -ne 0) {
        $status = '失败'
        $lastErrors = ($build.Output -split "`r?`n" | Where-Object { $_ -match ': error ' } | Select-Object -First 3) -join ' | '
        $detail = $lastErrors
    }
    elseif (-not $AllowWarnings -and -not $UpdateBaseline -and $null -ne $baselineWarnings -and $build.Warnings -gt $baselineWarnings) {
        # -UpdateBaseline 时本轮就是来重写基线的，不该因为“比旧基线多”判失败
        $status = '警告超标'
        $detail = "较基线多 $delta 条"
    }

    $results.Add([pscustomobject]@{
        Name     = $name
        Status   = $status
        ExitCode = $build.ExitCode
        Warnings = $build.Warnings
        Delta    = $delta
        Detail   = $detail
    })
}

$failed = @($results | Where-Object { $_.Status -eq '失败' -or $_.Status -eq '警告超标' })
$skipped = @($results | Where-Object { $_.Status -like '跳过*' })

if ($UpdateBaseline) {
    # 先继承旧基线：被跳过的工程（如安卓环境缺失时的 MapBoard.MAUI）Warnings 为 $null，
    # 不能因为它们没参与本轮构建就把已有条目删掉——删掉之后该工程就再也没人管警告了。
    $map = [ordered]@{}
    if ($baseline) {
        foreach ($property in $baseline.projects.PSObject.Properties) {
            $map[$property.Name] = [int]$property.Value
        }
    }
    foreach ($r in $results) {
        if ($null -ne $r.Warnings) { $map[$r.Name] = $r.Warnings }
    }
    $payload = [ordered]@{
        generatedAt = (Get-Date).ToString('O')
        sdkVersion  = (& dotnet --version).Trim()
        configuration = $configuration
        note          = '各工程允许的警告数上限（相等即通过，超过即失败）。有意增减时用 -UpdateBaseline 重写。'
        projects      = $map
    }
    $payload | ConvertTo-Json -Depth 4 | Set-Content -Path $baselinePath -Encoding utf8
    Write-Host "已更新警告基线：$baselinePath" -ForegroundColor Green
}

Write-Host ''
Write-Host '====== 验收汇总 ======' -ForegroundColor Yellow
$results | Format-Table -AutoSize Name, Status, Warnings, Delta, Detail | Out-String | Write-Host

if (-not $SkipGitCheck) {
    $porcelain = & git -C $repoRoot status --porcelain
    if ([string]::IsNullOrWhiteSpace($porcelain)) {
        Write-Host 'git 工作区：干净' -ForegroundColor Green
    }
    else {
        Write-Host 'git 工作区：不干净（验收要求提交后无改动）' -ForegroundColor Red
        $porcelain | Write-Host
        exit 1
    }
}

if ($failed.Count -gt 0) {
    Write-Host "验收失败：$($failed.Count) 个工程未通过" -ForegroundColor Red
    exit 1
}

if ($IncludeUi) {
    Write-Host ''
    Write-Host '====== 追加：UI 自动化冒烟 ======' -ForegroundColor Yellow
    # 本脚本已经构建过 UiTests 工程，直接复用产物
    & (Join-Path $PSScriptRoot 'verify-ui.ps1') -SkipBuild
    if ($LASTEXITCODE -ne 0) {
        Write-Host "UI 自动化未通过（退出码 $LASTEXITCODE）" -ForegroundColor Red
        exit 1
    }
}

Write-Host ("验收通过（通过 {0} 个，跳过 {1} 个）" -f ($results.Count - $skipped.Count), $skipped.Count) -ForegroundColor Green
exit 0
