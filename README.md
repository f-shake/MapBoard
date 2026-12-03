# 地图画板

## 简介

《地图画板》是一个以地图为底图的矢量画板软件，支持图层管理、分类上色、标签显示、简单分析、快速编辑等功能，上手简单、运行速度快。内置《GPX工具箱》，可以查看轨迹信息、编辑轨迹点并导出 GPX 文件。

## 运行环境

- 桌面版：Windows 10 1809 及以上 / Windows 11，**仅 64 位**。安装包为自包含版本，**无需预装 .NET**；若使用仓库产出的框架依赖版（`Generation/Publish/WPF`），需要 .NET 10 Desktop Runtime。地图渲染与 FileGDB 导入依赖 Microsoft Visual C++ 2015-2022 运行库（x64），安装程序会检测并提示。卸载会保留 `%LocalAppData%\MapBoard` 里的用户数据；若你把程序目录当便携数据目录（放 `CONFIG_HERE`），数据就在程序目录里，卸载前请先自行备份。
- 安卓版：Android 8.0（API 26）及以上，arm64。

## 结构

| 项目名称 | 介绍 |
| -------- | ---- |
| Model | 基础模型/数据类 |
| Core | 地理与地图工具类、输入输出、图层管理（桌面端与安卓端共用） |
| Presentation | 共享表现层：ViewModel、服务契约、设置（桌面端与安卓端共用） |
| Wpf | 内化的 WPF 界面基础层（窗口/控件基类、对话框、转换器、主题、单实例） |
| UI | 以 WPF 为技术的桌面端 GUI 程序 |
| MAUI | 以 MAUI 为技术的安卓轻量版程序 |
| Extension / Extension.AMap | 扩展接口与高德扩展实现，程序目录下的 `Extension.*.dll` 会在运行时被加载 |
| Tests / UiTests | 单元测试（xUnit）与界面自动化测试（FlaUI） |

## 构建

```powershell
# 桌面端调试构建：产物在 Generation/Debug/
dotnet build MapBoard.UI -c Debug

# 桌面端发布：四个变体 + NSIS 安装包，产物在 Generation/Publish/
.\build.ps1

# 安卓端 Release APK（需要 .NET 10 SDK、maui-android 工作负载、Android SDK/JDK，见 AGENTS.md）
.\build_apk.ps1
```

- `build.ps1` 产出 `WPF`（框架依赖）、`WPF_Contained`（自包含）、`WPF_NoGDAL`、`WPF_NoGDAL_Contained` 四个变体，并用 `WPF_Contained` 打安装包；安装包构建需要 NSIS 3.x（`makensis` 在 PATH 或 `C:\Running\nsis\makensis.exe`）。非交互运行（脚本/CI）加 `-NoPause` 跳过暂停与打开资源管理器。
- 发布版本号是单源的：改仓库根 `Directory.Build.props` 里的 `MapBoardReleaseVersion` / `MapBoardVersionCode`，桌面与安卓两个工程从它派生（其余工程保持 SDK 默认版本）；`AssemblyInfo.cs` 与 `installer.nsi` 的字面量由单测守护一致。
- 验收脚本：`scripts/verify.ps1`（构建验收唯一入口）、`scripts/verify-ui.ps1`（界面冒烟）。

## 截图

### 桌面版

主界面
![](imgs/MapBoard_1.jpg)

选择界面
![](imgs/MapBoard_2.jpg)

编辑界面
![](imgs/MapBoard_3.jpg)

GPX工具箱（截图为三维版本，GPX 工具箱已在 2026-12 重构中精简为二维，速度/高程图表等已移除）
![](imgs/GpxToolBox.jpg)

### 手机版

![](imgs/MAUI.jpg)

## 版本与发布

- 当前版本 **2026.12.5**（仓库根 `Directory.Build.props`）。
- 分发方式：GitHub tag + NSIS 安装包（自包含）。**MSIX / 微软商店渠道已于 2026-12 移除**（`MapBoard.Package` 工程删除）。
- 仓库地址：<https://github.com/f-shake/MapBoard>

## 现状说明

- 项目 2018 年末立项、2019 年初首次提交，长期单人维护。
- 2026-12 完成了一轮大重构：全面切到 .NET 10、升级依赖、去掉闭源 DLL、引入 MVVM 与依赖注入、清理全局静态状态与生命周期缺陷、安卓端改用原生界面外壳。重构过程与每批记录见 `docs/refactor/`。
- 历史原因，代码中仍有大量 code-behind 与早期风格，重构只做了“不改变功能与数据格式”的范围内。
