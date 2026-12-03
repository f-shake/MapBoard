param(
    [switch]$NoPause
)

$ErrorActionPreference = 'Stop'

function Show-Message {
    param ([string]$Message)
    Write-Output $Message
}

# 后台/非交互运行时没有控制台句柄，Clear-Host 会抛“句柄无效”，这里兜住。
function Clear-Screen {
    try {
        Clear-Host
    } catch {
    }
}

try {
    Show-Message "请先阅读 README"
    Show-Message "请确保："
    Show-Message "已经安装 .NET 10 SDK"
    Show-Message "已经安装 Microsoft Visual C++ 2015-2022 Redistributable（安装包启动时会检测并提示）"
    if (-not $NoPause) {
        pause
    }
    Clear-Screen

    # 检查.NET SDK
    try {
        dotnet | Out-Null
    } catch {
        throw "未安装.NET SDK"
    }

    Clear-Screen

    # 发布WPF应用
    function Publish-WPF {
        param (
            [string]$Configuration,
            [string]$OutputDir,
            [bool]$SelfContained,
            [bool]$SingleFile
        )

        Show-Message "正在发布WPF（$Configuration）到 $OutputDir"
        dotnet publish MapBoard.UI `
            -c $Configuration `
            -o $OutputDir `
            -r win-x64 `
            --self-contained $SelfContained `
            /p:PublishSingleFile=$SingleFile
        if ($LASTEXITCODE -ne 0) {
            throw "发布失败：$Configuration -> $OutputDir（退出码 $LASTEXITCODE）"
        }
    }

    # 先确认安装包工具存在，避免发布完 4 个变体才发现打不了包。
    $makensis = $null
    $command = Get-Command makensis -ErrorAction SilentlyContinue
    if ($command) {
        $makensis = $command.Source
    } elseif (Test-Path "C:\Running\nsis\makensis.exe") {
        $makensis = "C:\Running\nsis\makensis.exe"
    }
    if (-not $makensis) {
        throw "未找到 makensis.exe。把 NSIS 3.x 解压到 C:\Running\nsis（或加入 PATH）后重试；详见 README 发布章节。"
    }

    # 前置检查（.NET SDK、makensis）都通过后再清理旧产物，避免“工具没装却把上次的安装包删了”。
    if (Test-Path Generation/Publish) {
        Remove-Item Generation/Publish -Recurse -ErrorAction SilentlyContinue
    }

    # 四个发布变体：框架依赖/自包含 × 含 GDAL/不含 GDAL。
    # 注意：PublishSingleFile 会把被引用的托管程序集打进 exe，程序目录里就没有可反射加载的 Extension.*.dll 了；
    # 扩展加载器（MapBoard.UI/Util/ExtensionService.cs）是按程序目录 glob 找文件的，所以必须把扩展 DLL 拷回每个发布目录。
    $publishDirectories = @(
        "Generation/Publish/WPF",
        "Generation/Publish/WPF_Contained",
        "Generation/Publish/WPF_NoGDAL",
        "Generation/Publish/WPF_NoGDAL_Contained"
    )
    Publish-WPF "Release" "Generation/Publish/WPF" $false $true
    Publish-WPF "Release" "Generation/Publish/WPF_Contained" $true $true
    Publish-WPF "ReleaseWithoutGDAL" "Generation/Publish/WPF_NoGDAL" $false $true
    Publish-WPF "ReleaseWithoutGDAL" "Generation/Publish/WPF_NoGDAL_Contained" $true $true

    $extensionDlls = @(Get-ChildItem "Generation/Release" -Filter "Extension.*.dll" -File -ErrorAction SilentlyContinue)
    if ($extensionDlls.Count -eq 0) {
        throw "未找到扩展 DLL：Generation/Release/Extension.*.dll（扩展功能会不可用）。"
    }
    foreach ($directory in $publishDirectories) {
        $extensionDlls | Copy-Item -Destination $directory -Force
    }
    Show-Message "已复制扩展 DLL：$($extensionDlls.Name -join '、')"

    # 安装包固定用自包含变体：用户机无需预装 .NET 10 Desktop Runtime。
    $payload = "Generation/Publish/WPF_Contained/MapBoard.exe"
    if (-not (Test-Path $payload)) {
        throw "发布产物目录不存在：Generation/Publish/WPF_Contained，请先完成发布步骤。"
    }

    Show-Message "正在构建安装包"
    & $makensis installer.nsi
    if ($LASTEXITCODE -ne 0) {
        throw "makensis 失败（退出码 $LASTEXITCODE）"
    }

    Show-Message "正在清理"
    Remove-Item Generation/Release -Recurse -ErrorAction SilentlyContinue
    Remove-Item Generation/ReleaseWithoutGDAL -Recurse -ErrorAction SilentlyContinue

    Show-Message "操作完成"
    if (-not $NoPause) {
        Invoke-Item Generation/Publish
    }
} catch {
    Write-Error $_
    if (-not $NoPause) {
        pause
    }
    exit 1
}

if (-not $NoPause) {
    pause
}
