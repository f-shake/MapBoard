<#
.SYNOPSIS
    在已连接的安卓设备/模拟器上断言状态栏区域属于地图、导航条区域没有额外色带。

.DESCRIPTION
    B10.2 建立口径。状态栏区域的像素必须来自地图表面（平移地图后跟着变化），
    不能是一条静态色带；导航条区域应与底栏背景连续，不出现另一条色带。

    做法：
      1) 记录窗口 insets（状态栏高度、导航条高度）；
      2) 冷启动应用并确认前台就是应用（避免权限/崩溃对话框把断言误导成“静态色带”）；
      3) 在屏幕中部双击两次放大，让地图有纹理（世界范围外是棋盘格，平移几乎不变，容易误判）；
      4) 截图 A → 滑动平移地图 → 截图 B，比较状态栏区域的采样点变化比例；
         一次不通过再纵向平移试一次；
      5) 导航条：比较导航条内 3 行（20%/50%/80% 高度）与紧邻其上一行的中位色，全部接近才算通过。

    失败时保留截图（便于排查）；未传 -ScreenshotDir 时默认目录是脚本自己建的临时目录，成功才清理。
    多台设备同时在线时必须用 -Serial 指定，不会替你猜。

.PARAMETER Package
    应用包名。默认从 `pm list packages` 里找含 mapboard 的包，同时存在 debug/release 时优先 debug。
    显式传入时会先用 `pm path` 校验确实已安装。

.PARAMETER Serial
    设备序列号（`adb devices` 第一列）。只有一台在线设备时可省略。

.PARAMETER AdbPath
    指定 adb；默认从 ANDROID_HOME\platform-tools 或 C:\Android\sdk\platform-tools 查找。

.PARAMETER MinChangedRatio
    状态栏区域采样点“必须发生变化”的最小比例，默认 0.1。

.PARAMETER SettleSeconds
    冷启动后等待界面稳定的秒数，默认 8。

.PARAMETER GrantPermissions
    启动前用 `pm grant` 授权定位/通知（首次安装或重装后需要，否则会弹“需要权限”）。

.PARAMETER SkipPanCheck
    只检查导航条与 insets，不做出状态栏平移对比（快速冒烟用）。

.PARAMETER KeepScreenshots
    无论成功失败都保留截图。

.PARAMETER ScreenshotDir
    截图输出目录。传入时脚本只删自己生成的文件，不删除整个目录。
#>
[CmdletBinding()]
param(
    [string]$Package,
    [string]$Serial,
    [string]$AdbPath,
    [double]$MinChangedRatio = 0.1,
    [int]$SettleSeconds = 8,
    [switch]$GrantPermissions,
    [switch]$SkipPanCheck,
    [switch]$KeepScreenshots,
    [string]$ScreenshotDir
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$script:capturedFiles = New-Object System.Collections.Generic.List[string]
$script:environmentFailure = $false
$script:ownScreenshotDir = $false
$script:shotDir = $null
$script:adb = $null
$script:selectedSerial = $null

function Stop-Environment([string]$message) {
    # 环境/前置条件错误（退出码 2），与断言失败（退出码 1）区分开
    $script:environmentFailure = $true
    throw $message
}

function Find-Adb {
    if ($AdbPath) {
        if (-not (Test-Path -LiteralPath $AdbPath)) { Stop-Environment "adb 不存在：$AdbPath" }
        return (Resolve-Path -LiteralPath $AdbPath).Path
    }

    $candidates = @()
    if ($env:ANDROID_HOME) { $candidates += Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe' }
    $candidates += 'C:\Android\sdk\platform-tools\adb.exe'
    foreach ($candidate in $candidates) {
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    Stop-Environment '找不到 adb。请设置 ANDROID_HOME 或用 -AdbPath 指定。'
}

# 所有设备命令统一走这里，确保多设备时总是带 -s
function Invoke-Adb([string[]]$Arguments) {
    return (& $script:adb -s $script:selectedSerial @Arguments)
}

function Resolve-Device([string]$adb, [string]$requested) {
    $lines = @(& $adb devices 2>$null)
    $online = @($lines |
        Select-Object -Skip 1 |
        Where-Object { $_ -match '\tdevice$' } |
        ForEach-Object { ($_ -split '\t')[0].Trim() } |
        Where-Object { $_ })

    if ($online.Count -eq 0) {
        Stop-Environment '没有已连接的安卓设备/模拟器（adb devices 里没有 device）。'
    }
    if ($requested) {
        if ($online -notcontains $requested) {
            Stop-Environment ("指定的设备 {0} 不在在线列表里（在线：{1}）。" -f $requested, ($online -join '、'))
        }
        return $requested
    }
    if ($online.Count -gt 1) {
        Stop-Environment ("有 {0} 台设备在线（{1}），请用 -Serial 指定其中一台。" -f $online.Count, ($online -join '、'))
    }
    return $online[0]
}

function Resolve-Package([string]$adb, [string]$serial, [string]$requested) {
    if ($requested) {
        $path = (& $adb -s $serial shell pm path $requested 2>$null) -join ''
        if (-not $path) {
            Stop-Environment ("设备上没有安装指定的包：{0}（可用 -Package 留空让脚本自动查找）。" -f $requested)
        }
        return $requested
    }

    $installed = & $adb -s $serial shell pm list packages 2>$null |
        ForEach-Object { $_.ToString().Trim() -replace '^package:', '' } |
        Where-Object { $_ -match 'mapboard' }

    if (-not $installed) {
        Stop-Environment '设备上找不到含 mapboard 的已安装包。请先安装 APK，或用 -Package 指定。'
    }

    $debug = @($installed | Where-Object { $_ -match '\.debug$' })
    if ($debug.Count -gt 0) { return $debug[0] }
    return @($installed)[0]
}

function Read-Insets {
    $window = Invoke-Adb @('shell', 'dumpsys', 'window')
    $statusMatch = $window | Select-String -Pattern 'type=statusBars frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]' | Select-Object -First 1
    $navMatch = $window | Select-String -Pattern 'type=navigationBars frame=\[(\d+),(\d+)\]\[(\d+),(\d+)\]' | Select-Object -First 1
    if (-not $statusMatch -or -not $navMatch) {
        Stop-Environment '解析不到状态栏/导航条 inset（dumpsys window 里没有 InsetsSource frame）。'
    }

    $s = $statusMatch.Matches[0].Groups
    $n = $navMatch.Matches[0].Groups
    return [pscustomobject]@{
        StatusLeft   = [int]$s[1].Value
        StatusTop    = [int]$s[2].Value
        StatusRight  = [int]$s[3].Value
        StatusBottom = [int]$s[4].Value
        NavLeft      = [int]$n[1].Value
        NavTop       = [int]$n[2].Value
        NavRight     = [int]$n[3].Value
        NavBottom    = [int]$n[4].Value
    }
}

function Capture([string]$localPath) {
    if (Test-Path -LiteralPath $localPath) {
        # 不覆盖既有文件（-ScreenshotDir 可能是用户自己的截图目录）
        $directory = Split-Path -Parent $localPath
        $name = [System.IO.Path]::GetFileNameWithoutExtension($localPath)
        $extension = [System.IO.Path]::GetExtension($localPath)
        $localPath = Join-Path $directory ("{0}-{1}{2}" -f $name, (Get-Date -Format "yyyyMMdd-HHmmss"), $extension)
    }
    $remote = '/sdcard/b10_2_uibar.png'
    Invoke-Adb @('shell', 'screencap', '-p', $remote) | Out-Null
    if ($LASTEXITCODE -ne 0) { Stop-Environment 'screencap 失败。' }
    Invoke-Adb @('pull', $remote, $localPath) | Out-Null
    if ($LASTEXITCODE -ne 0 -or -not (Test-Path -LiteralPath $localPath)) { Stop-Environment 'adb pull 截图失败。' }
    Invoke-Adb @('shell', 'rm', '-f', $remote) | Out-Null
    $script:capturedFiles.Add($localPath) | Out-Null
    return $localPath
}

function Load-Bitmap([string]$path) {
    return [System.Drawing.Bitmap]::FromFile($path)
}

function Get-PixelKey($bitmap, [int]$x, [int]$y) {
    $c = $bitmap.GetPixel($x, $y)
    return ($c.R -band 0xFF) * 65536 + ($c.G -band 0xFF) * 256 + ($c.B -band 0xFF)
}

function Measure-ChangedRatio($before, $after, [int[]]$xs, [int[]]$ys) {
    $changed = 0
    $total = 0
    foreach ($y in $ys) {
        foreach ($x in $xs) {
            $total++
            $a = Get-PixelKey $before $x $y
            $b = Get-PixelKey $after $x $y
            $dr = [Math]::Abs((($a -shr 16) -band 0xFF) - (($b -shr 16) -band 0xFF))
            $dg = [Math]::Abs((($a -shr 8) -band 0xFF) - (($b -shr 8) -band 0xFF))
            $db = [Math]::Abs(($a -band 0xFF) - ($b -band 0xFF))
            if (($dr + $dg + $db) -gt 24) { $changed++ }
        }
    }
    if ($total -eq 0) { return 0 }
    return $changed / $total
}

function Get-RowMedian($bitmap, [int[]]$xs, [int]$y) {
    $rs = @(); $gs = @(); $bs = @()
    foreach ($x in $xs) {
        $c = $bitmap.GetPixel($x, $y)
        $rs += $c.R; $gs += $c.G; $bs += $c.B
    }
    $rs = $rs | Sort-Object; $gs = $gs | Sort-Object; $bs = $bs | Sort-Object
    $mid = [int]($rs.Count / 2)
    return @($rs[$mid], $gs[$mid], $bs[$mid])
}

function Remove-CapturedFiles {
    foreach ($file in $script:capturedFiles) {
        Remove-Item -LiteralPath $file -Force -ErrorAction SilentlyContinue
    }
    if ($script:ownScreenshotDir -and (Test-Path -LiteralPath $script:shotDir)) {
        Remove-Item -LiteralPath $script:shotDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}

$failed = $false
$keepScreenshots = [bool]$KeepScreenshots
try {
    $script:adb = Find-Adb
    $script:selectedSerial = Resolve-Device $script:adb $Serial
    $Package = Resolve-Package $script:adb $script:selectedSerial $Package

    Write-Host ("设备：" + $script:selectedSerial)
    Write-Host ("包名：" + $Package)

    if ($ScreenshotDir) {
        $script:shotDir = $ScreenshotDir
        $script:ownScreenshotDir = $false
    }
    else {
        $script:shotDir = Join-Path $env:TEMP 'mapboard-uibar'
        $script:ownScreenshotDir = $true
    }
    New-Item -ItemType Directory -Force -Path $script:shotDir | Out-Null

    if ($GrantPermissions) {
        foreach ($permission in @(
                'android.permission.ACCESS_FINE_LOCATION',
                'android.permission.ACCESS_COARSE_LOCATION',
                'android.permission.ACCESS_BACKGROUND_LOCATION',
                'android.permission.POST_NOTIFICATIONS')) {
            Invoke-Adb @('shell', 'pm', 'grant', $Package, $permission) | Out-Null
        }
    }

    # 冷启动一次，保证界面停在干净的主地图上（侧栏打开时状态栏区域是侧栏背景，测不出问题）
    Invoke-Adb @('shell', 'am', 'force-stop', $Package) | Out-Null
    Start-Sleep -Seconds 2
    Invoke-Adb @('shell', 'monkey', '-p', $Package, '-c', 'android.intent.category.LAUNCHER', '1') | Out-Null

    $focused = $false
    $deadline = (Get-Date).AddSeconds(60)
    while ((Get-Date) -lt $deadline) {
        Start-Sleep -Seconds 2
        $focusLine = Invoke-Adb @('shell', 'dumpsys', 'window') | Select-String -Pattern 'mCurrentFocus=' | Select-Object -First 1
        $focusText = if ($focusLine) { $focusLine.ToString() } else { '' }
        # 先判对话框/异常窗口，再判是否应用自身：部分系统对话框的标题里带包名
        # （例如 “Application Error: <package>”），先匹配包名会把它们当成“已在前台”。
        if ($focusText -and $focusText -notmatch 'launcher|Launcher' -and
            $focusText -match '需要权限|上一次崩溃|已停止运行|无响应|错误|失败|has stopped|isn''t responding|keeps stopping|Application Error|System UI') {
            Stop-Environment ("启动期被对话框挡住：{0}。请先手动关闭它，或用 -GrantPermissions 预授权。" -f $focusText.Trim())
        }
        if ($focusText -match [regex]::Escape($Package)) { $focused = $true; break }
    }
    if (-not $focused) {
        $currentFocus = (Invoke-Adb @('shell', 'dumpsys', 'window') | Select-String -Pattern 'mCurrentFocus=' | Select-Object -First 1)
        Stop-Environment ("应用没有进入前台（60 秒内焦点不是它）。当前焦点：{0}。" -f $currentFocus)
    }
    Start-Sleep -Seconds $SettleSeconds

    $insets = Read-Insets
    $shotA = Join-Path $script:shotDir 'statusbar-before.png'
    $shotA = Capture $shotA
    $bitmapForTexture = Load-Bitmap $shotA
    try {
        if (-not $SkipPanCheck) {
            # 地图区域（去掉状态栏、底栏与右侧按钮）采样，判断有没有可辨识的地图内容。
            # 离线、瓦片加载失败或空工程时这里是一片纯色（例如世界范围外的棋盘格），平移断言必然失败，
            # 但那不是“状态栏色带”，应报环境错误。只冒烟导航条（-SkipPanCheck）时不要求出图。
            $textureXs = @()
            for ($i = 10; $i -le 70; $i += 10) { $textureXs += [int]($bitmapForTexture.Width * $i / 100) }
            $textureYs = @()
            for ($i = 20; $i -le 70; $i += 10) { $textureYs += [int]($bitmapForTexture.Height * $i / 100) }
            $colors = @{}
            foreach ($y in $textureYs) {
                foreach ($x in $textureXs) {
                    $colors[(Get-PixelKey $bitmapForTexture $x $y)] = $true
                }
            }
            if ($colors.Count -lt 8) {
                Stop-Environment ("地图区域只有一个颜色（{0} 种采样色），看起来没有加载出地图内容。请联网后重试，或先导入一个地图工程再用本脚本断言。" -f $colors.Count)
            }
        }
    }
    finally {
        $bitmapForTexture.Dispose()
    }
    $bitmapA = Load-Bitmap $shotA
    $width = $bitmapA.Width
    $height = $bitmapA.Height

    Write-Host ("分辨率：{0}x{1}" -f $width, $height)
    Write-Host ("状态栏 frame：[{0},{1}][{2},{3}]；导航条 frame：[{4},{5}][{6},{7}]" -f `
        $insets.StatusLeft, $insets.StatusTop, $insets.StatusRight, $insets.StatusBottom, `
        $insets.NavLeft, $insets.NavTop, $insets.NavRight, $insets.NavBottom)

    $statusHeight = $insets.StatusBottom - $insets.StatusTop
    $statusSpanWidth = $insets.StatusRight - $insets.StatusLeft
    if ($statusHeight -le 0 -or $statusSpanWidth -lt [int]($width * 0.9)) {
        Stop-Environment '状态栏不在屏幕顶部（横屏或状态栏在侧边），本脚本按竖屏设计，请切回竖屏再跑。'
    }

    $navHeight = $insets.NavBottom - $insets.NavTop
    if ($navHeight -lt 0) { $navHeight = 0 }

    $failures = @()

    # 导航条：取导航条内 3 行，分别与紧邻其上一行比较；底栏背景应连续覆盖到导航条区域
    if ($navHeight -gt 0 -and $navHeight -lt [int]($height * 0.5)) {
        $navXs = @()
        for ($i = 3; $i -le 97; $i += 4) { $navXs += [int]($width * $i / 100) }
        $rowAbove = Get-RowMedian $bitmapA $navXs ($insets.NavTop - 8)

        foreach ($ratio in 0.2, 0.5, 0.8) {
            $yInside = $insets.NavTop + [int]($navHeight * $ratio)
            $rowInside = Get-RowMedian $bitmapA $navXs $yInside
            $diff = [Math]::Abs($rowAbove[0] - $rowInside[0]) +
                    [Math]::Abs($rowAbove[1] - $rowInside[1]) +
                    [Math]::Abs($rowAbove[2] - $rowInside[2])
            if ($diff -gt 18) {
                $failures += ("导航条区域与底栏不连续（y={0} 处中位色差 {1}）。" -f $yInside, $diff)
            }
        }
        if ($failures.Count -eq 0) {
            Write-Host '导航条：通过（3 行采样均与底栏连续）。'
        }
    }

    if (-not $SkipPanCheck) {
        $zoomX = [int]($width / 2)
        $zoomY = [int](($insets.StatusTop + $insets.NavTop) / 2)
        for ($i = 0; $i -lt 2; $i++) {
            Invoke-Adb @('shell', 'input', 'tap', $zoomX, $zoomY) | Out-Null
            Start-Sleep -Milliseconds 90
            Invoke-Adb @('shell', 'input', 'tap', $zoomX, $zoomY) | Out-Null
            Start-Sleep -Seconds 3
        }

        # 放大后重新截一张 A；Capture 遇到同名文件会自动加时间戳，不会覆盖旧图
        $bitmapA.Dispose()
        $shotA = Capture $shotA
        $bitmapA = Load-Bitmap $shotA

        $statusYs = @(
            [int]($statusHeight * 0.3),
            [int]($statusHeight * 0.5),
            [int]($statusHeight * 0.7)
        )
        $statusXs = @()
        for ($i = 15; $i -le 85; $i += 5) { $statusXs += [int]($width * $i / 100) }

        $panX1 = [int]($width * 0.8)
        $panX2 = [int]($width * 0.2)
        $panY = [int](($insets.StatusTop + $insets.NavTop) / 2)

        $bestRatio = 0
        for ($attempt = 0; $attempt -lt 2; $attempt++) {
            if ($attempt -eq 0) {
                Invoke-Adb @('shell', 'input', 'swipe', $panX1, $panY, $panX2, $panY, 300) | Out-Null
            }
            else {
                $panY1 = [int]($height * 0.7)
                $panY2 = [int]($height * 0.35)
                Invoke-Adb @('shell', 'input', 'swipe', [int]($width / 2), $panY1, [int]($width / 2), $panY2, 300) | Out-Null
            }
            Start-Sleep -Seconds 3

            $shotB = Join-Path $script:shotDir ("statusbar-after-{0}.png" -f $attempt)
            $shotB = Capture $shotB
            $bitmapB = Load-Bitmap $shotB
            $ratio = Measure-ChangedRatio $bitmapA $bitmapB $statusXs $statusYs
            Write-Host ("平移第 {0} 次后，状态栏区域变化比例：{1:P1}" -f ($attempt + 1), $ratio)
            $bitmapB.Dispose()
            if ($ratio -gt $bestRatio) { $bestRatio = $ratio }
            if ($ratio -ge $MinChangedRatio) { break }
        }

        if ($bestRatio -lt $MinChangedRatio) {
            $failures += ("状态栏区域在平移后没有变化（最大变化比例 {0:P1}，要求 ≥ {1:P1}）：该区域不是地图。" -f $bestRatio, $MinChangedRatio)
            Write-Host '可能原因：地图没出图（离线/瓦片失败/空工程）、有对话框挡住、或状态栏区域又出现静态色带。' -ForegroundColor Yellow
        }
        else {
            Write-Host ("状态栏：通过（平移后变化比例 {0:P1}）。" -f $bestRatio)
        }
    }
    else {
        Write-Host '已按 -SkipPanCheck 跳过状态栏平移断言。' -ForegroundColor Yellow
    }

    $bitmapA.Dispose()

    if ($failures.Count -gt 0) {
        $failed = $true
        Write-Host ''
        foreach ($failure in $failures) { Write-Host ("未通过：" + $failure) -ForegroundColor Red }
    }
    elseif ($SkipPanCheck) {
        Write-Host ''
        Write-Host '通过：导航条区域与底栏连续（-SkipPanCheck：未检查状态栏区域）。' -ForegroundColor Green
    }
    else {
        Write-Host ''
        Write-Host '通过：状态栏区域来自地图、导航条区域与底栏连续。' -ForegroundColor Green
    }
}
catch {
    $failed = $true
    Write-Host ''
    Write-Host ("错误：" + $_.Exception.Message) -ForegroundColor Red
}
finally {
    if ($failed) {
        $keepScreenshots = $true
        if ($script:capturedFiles.Count -gt 0 -or $script:shotDir) {
            Write-Host ("截图保留在：{0}" -f $script:shotDir) -ForegroundColor Yellow
        }
    }
    if (-not $keepScreenshots) {
        Remove-CapturedFiles
    }
}

if ($failed) {
    if ($script:environmentFailure) { exit 2 }
    exit 1
}
exit 0
