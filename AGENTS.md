# MapBoard（地图画板）— AGENTS.md

> 给在本仓库干活的 AI 代理和新同事：这是什么、怎么跑、哪些地方一碰就炸。
> 事实快照 **2026-12-04**（B13 收口；2026-12-05 精简重写，历史细节见下），分支 `refactor/v2`（2026-12 从 `origin/dev @ 6359ac6` 切出，.NET 10），master 仍是 `5f19ba1`。
> 历史详情（B0~B13 的实测记录、各批“现状”原文、libs/ 去向）已挪到 [docs/refactor/agents-history.md](docs/refactor/agents-history.md)；总规划与缺陷底账见 [2026-12-refactor-plan.md](docs/refactor/2026-12-refactor-plan.md)、[2026-12-baseline-inventory.md](docs/refactor/2026-12-baseline-inventory.md)。

## 1. 这是什么

以地图为底图的矢量画板：图层管理、分类着色、标签、查询筛选、绘制/编辑、简单分析（缓冲、相交、裁剪、擦除）、导入导出，内置二维 GPX 工具箱。2018-11 立项、单人维护，2025-11 停更后于 2026-12 在 `refactor/v2` 上重构。分发为 GitHub tag + NSIS 安装包；MSIX/商店渠道已移除；**无 CI、无遥测、无自动更新**。

## 2. 现状快照

- 分支 `refactor/v2`，基线 `origin/dev @ 6359ac6`（含 .NET 10 升级）；master `5f19ba1` 不动，B12 裁决暂不合并。
- 最新 tag `v20251002`；B12 未打新 tag。死分支 `origin/maui_track_db`、`origin/persistent_track`。
- 版本号单源：根 `Directory.Build.props` 的 `MapBoardReleaseVersion`（当前 `2026.12.5`）与 `MapBoardVersionCode`（`20261205`），UI AssemblyInfo、UI/MAUI csproj、`installer.nsi` 由 `VersionConsistencyTests` 守护一致。
- 测试口径：`scripts/verify.ps1` 是唯一验收入口，`scripts/verify-ui.ps1` 是 UI 冒烟入口；全量单测只在阶段四跑。

## 3. 仓库地图

| 工程 | 目标框架 | 职责 |
|---|---|---|
| `MapBoard.UI` | net10.0-windows10.0.19041 | WPF 桌面主程序（程序集名 `MapBoard`），约 15k 行 |
| `MapBoard.Core` | net10.0 | IO、图层模型、瓦片缓存、工程包；**桌面与安卓共用** |
| `MapBoard.Model` | net10.0 | 纯 DTO（样式、图层/工程信息、TrackInfo 等） |
| `MapBoard.Presentation` | net10.0 | 共享层：`ViewModelBase` + 服务接口 + 桌面/安卓 VM；**禁止引用 WPF/MAUI**（有单测守） |
| `MapBoard.Wpf` | net10.0-windows10.0.19041 | B5 从 FzLib 内化的 WPF 界面层（窗口/控件基类、SnakeBar、CommonDialog 家族、转换器、主题、单实例、文件关联） |
| `MapBoard.MAUI` | net10.0-android | 旧安卓轻量版（Esri MAUI SDK），由 `android/` 逐步替换 |
| `android/` | Gradle 8.14.3 / AGP 8.13.2 / Kotlin 2.3.20 / JDK 21 | 安卓原生客户端（Kotlin + Compose，四模块 `:contract`/`:domain`/`:data`/`:app`）；不参与 `dotnet build` 与 `verify.ps1` |
| `MapBoard.Extension(.AMap)` | net10.0 | 扩展接口 + 高德实现；程序目录 `Extension.*.dll` 反射加载 |
| `MapBoard.Tests` | net10.0-windows10.0.19041 | xUnit 单测（UseWPF，单线程；测界面层类型必须用它） |
| `MapBoard.UiTests` | net10.0-windows10.0.19041 | FlaUI/UIA3 窗口层自动化，黑盒驱动便携副本，**不引用 `MapBoard.UI`** |

`Generation/` 是全部构建产物（已 gitignore）；`libs/`（5 个闭源 DLL）与 `MapBoard.Package`（MSIX）已在 B5/B12 删除。脚本：`build.ps1`（桌面发布 + NSIS 安装包）、`build_apk.ps1`、`installer.nsi`、`scripts\*.ps1`（索引见 §9）。

## 4. 构建与运行

本机：Windows 10 19045，SDK 10.0.400（根 `global.json` 锁定，`rollForward=latestPatch`）；Android SDK `C:\Android\sdk`、JDK `C:\Android\jdk\jdk-21.0.2`。

```powershell
dotnet build MapBoard.UI -c Debug                     # 产物 Generation\Debug\（约 730 MB，首次 restore 约 3 分钟）
dotnet test MapBoard.Tests\MapBoard.Tests.csproj      # xUnit，单线程
.\scripts\verify.ps1                                  # 唯一验收入口：逐工程构建 + 警告基线 + 工作区干净
.\scripts\verify.ps1 -UpdateBaseline                  # 有意的警告增减时重建 scripts\verify-baseline.json
.\scripts\verify-ui.ps1                               # 窗口层 UI 冒烟（约 1 分钟）
.\scripts\prepare-testenv.ps1                         # 手测副本 C:\Running\MapBoard-test\app
```

- master 上需 `-p:LangVersion=12` 才能过 C# 14 的 `field`（报 CS9273）；dev 线（当前分支）不需要。
- `verify.ps1` 只统计本工程警告、排除 `NU*`（漏洞另用 `dotnet list package --vulnerable`），是上限口径；MAUI 缺 workload 时跳过属预期。UI 自动化只覆盖窗口层（启动、提示框、关闭时长、单实例、命令行报错），地图渲染与拖拽绘制仍靠手测。
- **手测只在副本里跑**：`App.xaml.cs` 启动把 CWD 设为 exe 目录，便携路径相对它解析；副本缺 `CONFIG_HERE` 会写真实 `%LocalAppData%\MapBoard`。性能锚点是日志里 `性能锚点:主窗口就绪 <ISO>` 与 `程序目录：…，当前目录：…`，改这两行要同步改 `measure-baseline.ps1`。

**桌面发布**：`build.ps1` 出 4 个变体到 `Generation/Publish/`——`WPF`（框架依赖）/`WPF_Contained`（自包含）/`WPF_NoGDAL`/`WPF_NoGDAL_Contained`，均单文件。`ReleaseWithoutGDAL` 是 MSBuild 配置名，靠 `RELEASEWITHOUTGDAL` 宏切掉 GDAL——**改名会静默把 GDAL 带回来**。末尾用 `WPF_Contained` 调 `makensis` 打安装包（本机 `C:\Running\nsis\makensis.exe`，需 NSIS 3.x），安装包 admin 提权、卸载保留用户数据。

**安卓（MAUI）**：`build_apk.ps1` 或 `dotnet build MapBoard.MAUI -f net10.0-android -c Debug`；先设 `ANDROID_HOME`/`JAVA_HOME`，否则 XA5300。手工装 APK 必须加 `-p:AndroidFastDeploymentType=None -p:EmbedAssembliesIntoApk=true`，否则启动即 `SIGABRT: No assemblies found`。签名口令明文在 `MapBoard.MAUI.csproj`（用户裁决维持现状）。

**安卓原生（`android/`）**：`scripts\verify-android-native.ps1`（单测 + assembleDebug + lint）；日常一律 debug 包，release 只在测性能时打。版本号配置期读根 `Directory.Build.props`；签名只从 `android/local.properties`（不入库，模板 `.example`）读，缺项时 debug 正常、release 配置期直接失败。轨迹记录期间只写 SQLite（`files/tracks/tracks.db`，WAL），停止时才生成 GPX（<2 点不生成），拷库要连 `-wal`/`-shm`。Esri 依赖只进 debug。根 `.gitignore` 的 `[Dd]ebug/` 会误伤 `android/app/src/debug|release`，已由下级否定规则覆盖并有测试守卫。

**`layers.json` 在 A6 起可写**（用户 2026-12-06 裁决）：可见性、顺序、分组、样式、视点、选中项都由手机写回，它是图层配置的唯一来源，`LayerPrefs` 已拆除；应用设置与界面状态（分组展开、分组/平铺）仍在 `files/prefs/settings.json`。写回走 JSON 树编辑（`LayersJsonPatcher`）+ 原子写 + 带时间戳的备份（留 3 份），行尾沿用原文件。桌面重新导包会覆盖手机上的这些设置，这是刻意的。

**模拟器**：`C:\Android\sdk\emulator`，AVD `MapBoard_API36`（headless + WHPX，免提权）；模拟器上必须编 x86_64（`-r android-x64`），arm64 包会卡启动画面。状态栏像素断言用 `scripts\verify-android-uibar.ps1`。

**运行时目录**：`%LocalAppData%\MapBoard\{config.json,Data,Backup,Logs,Cache,Record,Download}`；程序目录放 `CONFIG_HERE`（或上级 `CONFIG_UP`）切便携。日志 `Logs\MapBoard.log`。

## 5. 数据格式与兼容底线（重构不能丢）

- 工程 = `Data\...\layers.geodatabase`（Esri 移动地理数据库）+ `layers.json`（图层与样式）；单图层包 `style.json`；`.mbmpkg`/`.mblpkg` 是 zip 容器。
- **没有版本号字段**：JSON 靠“缺字段即旧版”兼容，另有一次性的 `VersionTransition`（Symbols→Renderer）；旧 Shapefile 工程打开时由 `PackageMigration` 迁入 MGDB。
- 扩展：`Extension.*.dll` 反射加载，**无版本、无签名，失败被 `catch{}` 吞掉**——改接口签名等于静默废掉第三方扩展。
- 坐标：WGS84/GCJ02/BD09 三种（没有 CGCS2000）；GPX 导入 GCJ02 底图自动纠偏；非 ASCII 字段名转拼音入库。境外不纠偏：`OutOfChina` 四向判断（港澳台按矩形口径仍算境内）。
- 导入：Shapefile、MGDB、mbmpkg/mblpkg、KML/KMZ、GeoJSON、GPX、CSV（含 X/Y）、照片位置、FileGDB（需 GDAL）、MMPK、WMS、瓦片源；导出：mbmpkg、KMZ、GeoJSON、OpenLayers 目录、Shapefile、属性表 CSV、顶点 CSV。
- 交互：Ctrl+Z/Shift+Z/Y 只作用于图形编辑器（应用级历史无快捷键）；Enter/Space 起止绘制、Esc 取消、Delete 删节点/要素；选择时 Ctrl 先清后选、Alt 反选、Shift 跨图层；框选 Ctrl 相交、否则包含；吸附用 Esri `SnapSettings`。**按键语义以代码为准**。

## 6. 架构现状

MVVM 已全覆盖：桌面与安卓的视图都迁到 `MapBoard.Presentation` 的 VM（`SplashWindow`、`App` 等生命周期类保留 code-behind），PropertyChanged.Fody 全仓清零，静态访问点（`AppServices`/`Config.Instance`/`FolderPaths`/`MainPage.Current` 等）已清零，改为构造注入 + DI；地图交互统一走 `IMapInteractionService` + `IMapViewRegistry`（弱引用），两个 MapView 有 `Teardown()` 退订。键盘分发仍在 `MainMapView.OnPreviewKeyDown` 一处，全仓无 `InputBindings`。

**ArcGIS 是硬绑定**：WPF 侧大量 MapView 引用，编辑依赖 `GeometryEditor`/`SnapSettings`，数据存 Esri MGDB；换引擎 = 换数据格式 + 重写编辑/符号/查询 + 双平台重写。

已知残余：布局面板嵌套 `ScrollViewer` + 缩放动画（历史上多次滚动失效/CPU 高）；Core 有 5 处空 `catch{}`、18 处抛泛型 `Exception`；log4net 只在 WPF 初始化；全局异常处理只在 `#if !DEBUG` 生效；ArcGIS 水印靠给 MapView 设负 `Margin` 裁掉（合规风险）。

## 7. 雷区清单（动手前扫一眼）

1. **编码**：本机 `.ps1` 必须存 UTF-8 **带 BOM**（PowerShell 5.1 会按 GBK 解码无 BOM 文件）；全仓只剩 `ColorPicker.xaml.cs` 一个非 UTF-8 文件，新建文件一律 UTF-8。
2. **GDAL**：安装路径必须全 ASCII；只在首次导入 FileGDB 时 `GdalBase.ConfigureAll()`，启动不注册。
3. **端口**：单实例 IPC 固定 TCP 23456；安卓内置 FTP 固定 2222。
4. **密钥**：APK 签名口令与 `MapBoard.MAUI/keys/key.keystore` 明文在库，**按用户裁决维持现状**（遗留项）。
5. **构建产物**只进 `Generation/`；别提交 `bin/`、`obj/`。
6. **跨端**：改 `MapBoard.Core` 时记住安卓也引用它，且安卓不走 GDAL 路径。
7. **对话框基类**是 `MapBoard.Wpf.CommonDialog.CommonDialog`（iNKORE `ContentDialog`），不要再去找 DLL；`SimpleStackPanel` 在 `iNKORE.UI.WPF` 程序集，xmlns 是 `http://schemas.inkore.net/lib/ui/wpf`、XAML 前缀 `ikw:`（用 `ui:` 会 MC3074）。
8. **数据迁移**：`PackageMigration.cs` 有一段条件疑似写反（`oldFields == null` 就抛，后续分支不可达）；`MobileGeodatabase.cs` 有空 catch 让 `Current` 可能为 null。改前先补测试。
9. **启动期弹框**：`CommonDialog` 必须等窗口首次渲染（`ContentRendered`）之后弹；在 `InitializeAsync` 里直接调用会永久挂起，且静态 `CurrentDialog` 队列会把后续提示一起堵死。新增启动期提示同样挂到 `MainWindow_ContentRendered`。

## 8. 已定决策（已拍板，不要重新讨论）

- 全部工程 .NET 10，不做 .NET 11/双 SDK；地图引擎 Esri ArcGIS Runtime 200.8.3（只升补丁，不升 300.x）；数据格式不改；UI 框架不换（桌面 WPF、安卓 MAUI，桌面 UI 库用 iNKORE）。
- MVVM 全覆盖（CommunityToolkit.Mvvm）；仅地图控件、自绘控件、拖拽适配、11 个 CommonDialog 薄壳、窗口生命周期保留 code-behind。
- 功能收缩：无三维、无瓦片下载拼接、GPX 二维精简；放弃带样式 GeoJSON、安卓 GeoShare 与码表；保留扩展机制/高德、FileGDB/GDAL、安卓 FTP/属性表。
- 本轮不做性能专项，只修台账里属正确性/生命周期的缺陷并不退化。
- 流程：每批一次完整五阶段 + 独立 commit（标题 `B<N>: ...`），不打每批 tag、不 push；B12 裁决暂不合并 dev/master、不打发布 tag、不建 CHANGELOG。

## 9. 工作约定与文档

- 注释、文档、提交用中文，引号用 “”，不用直角引号；测试代码的标识符一律用英文（注释、断言消息、测试数据里的中文不受影响）。
- 文档：`README.md`（简介、运行环境与现状）、`日志.md`（2018–2025 开发日记，**不是 changelog**）、`docs/refactor/`（规划、底账、每批计划与 checklist）、[agents-history.md](docs/refactor/agents-history.md)（历史详情）。
- 脚本索引：`verify.ps1`（`-SkipAndroid`/`-UpdateBaseline`/`-IncludeUi`）、`verify-ui.ps1`、`verify-smoke.ps1`、`prepare-testenv.ps1`/`restore-testdata.ps1`、`measure-baseline.ps1`、`collect-bindings.ps1`、`collect-bindings-android.ps1`（要求 `ours=0`）、`verify-android-uibar.ps1`、`install-android-deps.ps1`、`verify-android-native.ps1`。
- `.editorconfig` 只关了 CS0168/CA1416，没有风格约束；不要无故做大范围格式化提交。
- 本文件随事实更新：改了构建方式、分支策略或数据格式，请同步改这里并标日期。
