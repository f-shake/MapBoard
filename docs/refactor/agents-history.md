# MapBoard — AGENTS.md 历史存档

> 从根 `AGENTS.md` 挪出来的历史详情（原文件 2026-12-05 版，事实快照 2026-12-01）。
> 现行约定与雷区看根 [AGENTS.md](../../AGENTS.md)；每批的完整过程另见 `docs/refactor/2026-12-*` 计划与 `docs/refactor/checklists/`。
> 本文件只作追溯用，里面的“现状”“当前”字样都指当时，不要当现行事实。

## 1. libs/ 的 5 个 DLL 去哪了（B5 已全部删除）

B5 之前 `libs/` 里有 5 个闭源托管 DLL，没有源码。B4 把我们的代码从 `FzStandardLib` 上摘下来（改成 NuGet `FzLib 3.3.6`），B5 把 `FzCoreLib.Windows` / `ModernWpf.FzExtension` 里**真正用到的那部分**源码内化进 `MapBoard.Wpf` 并换掉桌面 UI 库，于是 5 个 DLL 连同 `libs/` 目录、sln 里的 `libs` 解决方案文件夹一起删除。

| 文件 | B5 之前谁在用 | B5 之后 |
|---|---|---|
| `FzCoreLib.Windows.dll` | 仅 UI（`FzLib.WPF.*` 控件/转换器/SnakeBar/动画/主题、`FzLib.Program` 单实例与文件关联、`FzLib.Device` 热键钩子） | 用到的部分（约 2 千行）搬进 `MapBoard.Wpf`；`FzLib.Device`、`TrayIcon`、`Startup`、`PanelExport` 等全仓零引用的部分**不搬** |
| `ModernWpf.FzExtension.dll` | 仅 UI（`CommonDialog` 家族 + 主题辅助） | 搬进 `MapBoard.Wpf.CommonDialog` / `MapBoard.Wpf.Theme`，并把内核从 ModernWpf 换到 iNKORE |
| `FzStandardLib.dll` | 无人直接引用（B4 起），只作为上面两个 DLL 的运行时依赖被带进输出 | 随两者一起删；`SingleInstance` 自写为命名互斥量后，`SimplePipe` 那条运行时义务也消失 |
| `WindowsAPICodePack.FzExtension.dll` | 无人引用（`012895a` 起废弃） | 删除 |
| `Interop.IWshRuntimeLibrary.dll` | 无人引用（类型已内嵌在 `FzCoreLib.Windows`） | 删除 |

历史提醒：`FzStandardLib` 内部引用过 Newtonsoft 13、CsvHelper **27**、AutoMapper **10**、System.Data.SQLite 1.0.113，与项目中央包版本不一致——这批版本风险随 DLL 删除一起消失。现在仓库里**没有任何闭源二进制**，唯一的二进制依赖是 NuGet 包（Esri、iNKORE、FzLib 等）。

## 2. 构建与运行的详细记录（原 §4 正文）

本机实测环境（B1 之后）：Windows 10 19045，.NET SDK **8.0.403 / 10.0.400**，根 `global.json` 锁 `10.0.400`（`rollForward: latestPatch`），仓库内 `dotnet --version` 恒为 `10.0.400`。

**安卓工具链（B1 装好）**

- `dotnet workload list` 含 `maui-android`（清单 `10.0.110/10.0.100`）；装它不需要提权，命令是 `dotnet workload install maui-android`。
- Android SDK 在 `C:\Android\sdk`（platform-tools 37.0.3、platforms/android-36、build-tools/36.0.0、cmdline-tools/latest），JDK 在 `C:\Android\jdk`（Microsoft OpenJDK 21）；用户环境变量 `ANDROID_HOME` / `JAVA_HOME` 指向它们。
- **`dl.google.com` 的 .NET TLS 握手会失败**（`XAIAD7000`/`SSL connection could not be established`），所以 `dotnet build -t:InstallAndroidDependencies` 在本机不可用；本机是用 `curl` 直连 `https://dl.google.com/android/repository/*.zip` 手工解压安装的。要复现/升级 SDK 时同样走这条路（`scripts\install-android-deps.ps1` 里记了流程）。
- 构建安卓只跑 `-f net10.0-android` 单目标：工程在 Windows 上会自动追加 `net10.0-windows10.0.22621.0`，那个目标需要 `maui-windows`，本轮不装。

**桌面端（当前 refactor/v2 基线可直接构建）**

```powershell
dotnet build MapBoard.UI -c Debug      # 产物：Generation/Debug/
.\Generation\Debug\MapBoard.exe        # 直接运行（Debug 输出目录不按 TFM 分层）
```

**坑**：在 master 上不加 `-p:LangVersion=12` 会因 C# 14 的 `field` 关键字报 `CS9273` 构建失败；**dev 线已由 `68056d9` 修掉，当前分支不需要该参数**。`Generation/Debug` 输出约 730 MB（Esri 运行时 + GDAL 原生库占大头），首次 restore 约 3 分钟。根 `global.json` 已锁 `10.0.400`。

**单元测试（B0 新增）**

```powershell
dotnet test MapBoard.Tests\MapBoard.Tests.csproj      # xUnit，net10.0-windows（B5 起），单线程（xunit.runner.json）
```

> B5 起测试工程是 `net10.0-windows10.0.19041` + `UseWPF` 并引用了 `MapBoard.Wpf`——界面层的转换器/对话框条目/单实例/文件关联只有这样才能测到。测试不开窗口、仍是单线程。

**验收脚本（B0 新增，唯一验收入口）**

```powershell
.\scripts\verify.ps1                  # 自动发现并构建全部可构建工程 + 对比警告基线 + 检查工作区干净
.\scripts\verify.ps1 -UpdateBaseline  # 有意的警告增减时重写 scripts\verify-baseline.json
```

- 不直接构建 `地图画板.sln`（按工程单独构建更易定位失败；历史上含 wapproj，`MapBoard.Package` 已于 B12 删除）。
- `MapBoard.MAUI` 在缺 `maui-android` workload 时显示“跳过”，属预期；`-IncludeAndroid` 可强制包含。
- 警告基线只统计“属于该工程”的编译/MSBuild 警告，不计依赖工程重复输出、也不计 `NU*` 漏洞告警（漏洞依赖用 `dotnet list package --vulnerable` 单独跟踪）；所以它是个上限，增量构建更少不会误报。
- 全量单测只在阶段四跑；开发中只跑相关测试文件。

**UI 自动化（B0 后新增）**

```powershell
.\scripts\verify-ui.ps1                                        # 同步/还原副本 → 跑全部 UI 用例（约 1 分钟）
.\scripts\verify-ui.ps1 -Filter "FullyQualifiedName~DataQuarantineTests"
.\scripts\verify.ps1 -IncludeUi                                # 构建验收通过后追加 UI 冒烟
```

- 只覆盖**窗口层**：主窗口出现、启动期提示框文案、数据损坏隔离提示、关闭时长、单实例、命令行启动的报错路径。地图渲染内容（ArcGIS 原生渲染，UIA 里只有一个控件）与鼠标拖拽绘制**不在可见范围**，仍归手测；有效 `.mbmpkg` 的导入流程因缺样本未覆盖（只覆盖了“文件不存在”的报错分支）。
- 需要已登录且**未锁屏**的交互式桌面会话；锁屏 / RDP 断开时 UIA 不可靠，所以不放进 `verify.ps1` 默认路径，也无 CI。
- 提示框是 iNKORE（原 ModernWpf）的 `ContentDialog`，渲染在**主窗口内部**（不是独立顶层窗口）；识别靠主窗口 UIA 子树里 `AutomationId=PrimaryButton` 且文案为 确定/关闭 的按钮（工具栏的“导入/导出/目录/绘制”也占用同名 id，必须按文案过滤）。
- 用例串行（`xunit.runner.json` + `[CollectionBehavior(DisableTestParallelization)]`）：共用一个副本、一套单实例 IPC（TCP 23456）和一份日志。脚本只在副本目录内按 **exe 全路径** 清理残留进程，不会杀用户自己开着的画板。

**手测与性能基线（B0 新增）**

```powershell
.\scripts\prepare-testenv.ps1     # 建 C:\Running\MapBoard-test\app：构建输出副本 + CONFIG_HERE + 种子数据
.\scripts\restore-testdata.ps1    # 把副本的 config.json/Data/Backup 还原到种子状态
.\scripts\measure-baseline.ps1    # 三项性能基线（各 3 次取中位数）→ docs\refactor\baseline-perf.json
```

- **手测只允许在副本里跑**：`App.xaml.cs` 启动即把 CWD 设为 exe 目录，便携路径相对 exe 目录解析；副本没有 `CONFIG_HERE` 会退回写真实 `%LocalAppData%\MapBoard`。所以先 `cd C:\Running\MapBoard-test\app` 再运行其中的 `MapBoard.exe`。
- 性能锚点是日志行 `性能锚点:主窗口就绪 <ISO 时间>`（`MainWindow.InitializeAsync` 末尾）与 `程序目录：…，当前目录：…`（`App.InitializeLogs` 之后）。改这两行要同步改 `scripts\measure-baseline.ps1` 与基线记录。

**桌面端发布**（`build.ps1`，产出 4 个变体到 `Generation/Publish/`）

| 目录 | 配置 | 形态 |
|---|---|---|
| `WPF` | Release | 框架依赖 + 单文件 |
| `WPF_Contained` | Release | 自包含 + 单文件 |
| `WPF_NoGDAL` | ReleaseWithoutGDAL | 同上，但剔除 GDAL（不支持 FileGDB 导入） |
| `WPF_NoGDAL_Contained` | ReleaseWithoutGDAL | 同上 |

`ReleaseWithoutGDAL` 是 **MSBuild Configuration 名**，靠自动生成的 `RELEASEWITHOUTGDAL` 宏切掉 Gdb 相关代码——**改配置名会静默把 GDAL 带回来**。

**B12 起 `build.ps1` 末尾自动打安装包**：用 `WPF_Contained`（自包含，用户机无需装 .NET）作安装源，调 `makensis installer.nsi` 输出 `Generation/Publish/MapBoardSetup_2026.12.5_*.exe`；缺 `makensis` 时脚本明确报错。本机 `makensis` 在 `C:\Running\nsis\makensis.exe`（NSIS 3.10 由 7-Zip 解包，免安装、免提权）。安装包声明 `RequestExecutionLevel admin`，安装/卸载会弹 UAC；卸载保留 `%LocalAppData%\MapBoard` 用户数据。

**安卓端（B1 起本机可构建）**：`build_apk.ps1` 用 `-f net10.0-android -r android-arm64`，需要 .NET 10 SDK + `maui-android` workload + `C:\Android\sdk` + JDK（实际路径是 `C:\Android\jdk\jdk-21.0.2`，**不是** `C:\Android\jdk`；B2 实测）。构建前必须设置 `ANDROID_HOME` 与 `JAVA_HOME`，否则报 XA5300：`$env:ANDROID_HOME='C:\Android\sdk'; $env:JAVA_HOME='C:\Android\jdk\jdk-21.0.2'`。日常构建验证用 `dotnet build MapBoard.MAUI -f net10.0-android -c Debug`。**手工装 APK 到设备时**（非 IDE 部署）必须加 `-p:AndroidFastDeploymentType=None -p:EmbedAssembliesIntoApk=true`，否则 Debug 包缺程序集，启动即 `SIGABRT: No assemblies found in .../.__override__ ... Assuming this is part of Fast Deployment`（B2 平板手测实测）。签名配置（keystore 路径、别名、口令）明文写在 `MapBoard.MAUI.csproj:258-261`（**B12 按用户裁决维持现状**，遗留项）。**B10 起绑定诊断**：MAUI 的绑定失败只在 `Microsoft.Maui.RuntimeFeature.EnableDiagnostics` 开启时通过 `BindingDiagnostics.BindingFailed` 事件出来（默认关闭，且不经过 Trace），验证构建要加 `-p:EnableDiagnostics=true`；真机采集用 `scripts\collect-bindings-android.ps1`（无设备时会明确报错），要求 `ours=0`。

**安卓原生（Kotlin + Compose，A1 起）**：`android/` 是独立 Gradle 工程，不参与 `dotnet build` 与 `verify.ps1`。构建前置：`JAVA_HOME=C:\Android\jdk\jdk-21.0.2`、`ANDROID_HOME=C:\Android\sdk`；日常验收用 `scripts\verify-android-native.ps1`（单测 + assembleDebug + lint，`-SkipLint`/`-SkipTests`/`-IncludeRelease`）。版本号与桌面同源：`android/app/build.gradle.kts` 在配置期读根 `Directory.Build.props` 的 `MapBoardReleaseVersion`/`MapBoardVersionCode`，不写死。签名只从 `android/local.properties`（不入库，模板 `local.properties.example`）的 `mapboard.keystoreFile`/`keystoreAlias`/`storePassword`/`keyPassword` 读；缺项时 debug 正常、release 在配置期直接失败。`namespace` 与 `applicationId` 相同（`com.fshake.mapboard`，debug 加 `.debug`），没有 MAUI 那套关键字拆分。地图探针数据用 `adb push` 到 `files/spike/layers.geodatabase`。**轨迹（A4 起）**：记录期间只写 SQLite（应用私有 `files/tracks/tracks.db`，WAL 模式，库与 GPX 同目录便于一次 `run-as` 拷出对账），停止时才生成 `files/tracks/<会话名>.gpx`，少于 2 个点不生成文件；拷库必须连 `-wal`/`-shm` 一起（`adb exec-out run-as <pkg> cat`），只拷 `tracks.db` 会读到旧快照。Esri 依赖只进 debug（`debugImplementation`），release 包不带地图 SDK。**注意根 `.gitignore` 的 `[Dd]ebug/`/`[Rr]elease/` 会误伤 `android/app/src/debug|release`，`android/.gitignore` 已用下级否定规则覆盖，并由 `AndroidVersionSourceTests` 守卫。**

**安卓模拟器（B10.2 起本机可用）**：`C:\Android\sdk\emulator` + `system-images;android-36;google_apis;x86_64`，AVD `MapBoard_API36`（默认 headless 运行、WHPX 加速，无需提权；也可带窗口运行，窗口位置有时会落在屏幕外，可用 Win32 `MoveWindow` 挪回）。**模拟器上必须编 x86_64 包**（`-r android-x64`，并加 `-p:AndroidFastDeploymentType=None -p:EmbedAssembliesIntoApk=true`）；arm64 包在 x86_64 镜像上会卡在启动画面。状态栏/导航条观感用 `scripts\verify-android-uibar.ps1` 断言（多设备要 `-Serial`；失败保留截图；环境错误 exit 2 / 断言失败 1）。

**MSIX**：已移除（B12 按用户裁决不再走商店渠道，`MapBoard.Package` 工程与图标已删；本机 Windows Kits 只有 26100 也是当初无法打包的原因）。

**运行时数据目录**：`%LocalAppData%\MapBoard\{config.json, Data, Backup, Logs, Cache, Record, Download}`。程序目录放 `CONFIG_HERE` 或上级目录放 `CONFIG_UP` 可切便携模式。日志 `Logs\MapBoard.log`，log4net 滚动保留 100 份。

## 3. 架构演进（B6~B11 各批“现状”原文）

> **B6 之后的现状（2026-12-02）**：`MapBoard.Core`/`MapBoard.Model` 已**去掉 Fody**（116 个属性改 CommunityToolkit 的 `SetProperty`），`MapBoard.UI` 仍然保留织入（34 类 138 属性，B9 收口）；桌面端已有 8 个对话框是「薄壳 + ViewModel」；`MapBoard.Presentation` 与 DI 容器已就位。上面这段描述对主窗口、各面板、地图交互仍然成立。
>
> **B7 之后的现状（2026-12-02）**：地图交互有了统一门面 `MapBoard.Presentation.IMapInteractionService`（桌面实现 `MapBoard.UI/Mapping/MapInteractionService.cs`：绘制/选择/吸附/定位/POI 叠加/取几何）。地图视图的两个 `static List` 实例表与 `static BoardTask` 已删除，进程内“有哪些地图视图”改由可注入的 `IMapViewRegistry`（弱引用）回答；`MainMapView`/`GpxMapView` 都实现了 `Teardown()`，窗口关闭时退订事件、停掉循环、注销自身。`EditorHelper`/`SelectionHelper` 降为程序集内可见，对外统一走 `Interaction`。**键盘分发仍在 `MainMapView.OnPreviewKeyDown` 一处**，全仓没有 `InputBindings`。剩下的 Fody 织入面与各 Bar/对话框的订阅迁移留 B8/B9。
>
> **B8 之后的现状（2026-12-02）**：18 个视图有了独立 VM——9 个对话框、3 个扩展面板、5 个 Bar、GpxWindow 左栏；View 只留控件操作、窗口生命周期与地图交互。门面补齐了 Bars 需要的读写能力（`DrawingAttributes`/`EditAsync`/`SelectedLayer`）与对话框需要的 `ZoomToGeometryAsync`/`GetRectangleAsync`，`StateChanged` 的参数带上变化图层。新增 `IPoiSearchService`/`IRouteSearchService`/`IReGeoCodeService`/`IMapOverlayService`，`FeatureSelectionInfo` 搬到 Core、`BaseLayerTypeExtensions` 搬到 Model、`UiThreadBatcher` 下沉到 `MapBoard.Presentation`。**SettingDialog 按裁决移入 B9**（与 `Config.Instance` 的 x:Static 收口同批）。EPX 工具箱侧栏改为“支持选点才显示按钮”。

> **B9 之后的现状（2026-12-02）**：白名单里最后 6 个视图也迁完了——`SettingDialog`、`BaseLayersPanel`、`LayerListPanel`、`LayerSettingPanel`、`MapViewSidePanel`、`MainWindow`；`SplashWindow` 与 `App` 判定为窗口/Application 生命周期类，不迁。**全仓 PropertyChanged.Fody 清零**（`FodyWeavers.xml`、3 个遗留 `.xsd`、两处包引用全删），桌面端不再有任何织入属性。`Config` 搬到 `MapBoard.Presentation` 并直接实现 `ISettingsService`（命名空间仍是 `MapBoard`、`config.json` 形状不变），`ViewModelBase` 用 `Settings { get; init; }` 把它发给所有 VM；XAML 里 24 处 `x:Static Config.Instance` 全部改 `{Binding Settings.Xxx}`。新增服务 `INavigator`（应用级重启）、`IMapFileService`（导入/导出路径与动作）、`IBaseLayerService`（底图可见性/透明度/样式）、`ITileCacheService`（缓存清理与合并）。侧栏的 20 Hz 常驻循环换成「有请求才启动、队列空即停」的按需定时器，比例尺/层级计算下沉到 `MapScaleCalculator`。**注意测试工程的边界**：`MapBoard.Tests` 不引用 `MapBoard.UI`，所以纯 WPF 逻辑（例如像素→位图）要放进 `MapBoard.Wpf` 才测得到。

> **B10.1 之后的现状（2026-12-02）**：安卓界面外壳整体换原生——菜单用 `Android.Widget.PopupMenu`（带标题的走 Material 列表对话框），长任务提示用原生不可取消进度框，设置/查询/图层样式/属性表/属性列表五个内容视图由原生对话框承载（`Views/Hosting/NativeDialogHost.cs`），CommunityToolkit.Maui 的 `Popup` 在 MAUI 端一处不剩；`ListView`（6 处）与 `TableView`（1 处）换 `CollectionView`，图层面板用 `IsGrouped` 原生分组（`LayerGrouping` 在共享层）。安全区由平台 insets 监听提供；**MAUI 10 会按 `SafeAreaEdges` 默认给 `Layout` 补系统栏内边距**，所以页面根/地图行/`MapPage` 根 Grid 必须显式写 `None`（B10.2 查明状态栏黑带根因就是漏写；同一原因造成侧栏双倍留白，B10.2 修 D84）。退出统一 `MainActivity.ExitApp()`；崩溃日志按“异常类型 + 首个业务帧”60 秒节流（`CrashLogThrottle`）。详见 [checklists/B10.1.md](docs/refactor/checklists/B10.1.md)。**安卓 9 个 ViewModel 仍是手写 INPC，静态入口仍在**，属 B11。

> **B10 之后的现状（2026-12-02）**：`MapBoard.MAUI` 接入 `MapBoard.Presentation`（绑定分类）；安卓 `Config` 改名 `MobileConfig`（避开 CS0436）；`PopupMenu` 按 CommunityToolkit.Maui 16 的 v2 API 重写（`Margin` + `H/V=Start` 锚定、翻转/钳制、去视觉树反查），依赖升到 CT.Maui 16.0.0 + Maui.Controls 10.0.110；新增绑定失败采集（`BindingDiagnostics.BindingFailed` + 验证构建 `-p:EnableDiagnostics=true`）与 `scripts/collect-bindings-android.ps1`；修 D22。详见 [checklists/B10.md](docs/refactor/checklists/B10.md)。**安卓 ViewModel 与静态入口留 B11。**

> **B11 之后的现状（2026-12-03）**：安卓端完成 MVVM 迁移与静态入口清零。8 个手写 INPC ViewModel 全部迁入 `MapBoard.Presentation/ViewModels/Mobile/`（新增页面/浮条/对话框共 12 个 VM，基类 `MobileViewModelBase`）；`MainPage.Current`（35 处）、`MainMapView.Current`（73 处）、`MainMapView.instances`/`currentStatus`、`MobileConfig.Instance`（34）、`TrackService.Current` 与静态事件（16）、`MenuService.Instance`（8）、`NativeBusyIndicator.Instance`、静态类 `SafeArea`、`App.Services`、`ProgressPopup` 全部删除，改为 `MauiProgram` 全量 DI（14 服务 + 7 VM + `MainPage`）+ 构造注入；`DisplayAlert` 28 处、`DisplayActionSheet` 3 处归零。新增共享契约 `IMobileSettingsService`/`ITrackService`（含 `TrackLocationSnapshot`）/`ISafeAreaService`/`IMobileShell`/`IMobileStoragePaths`/`IMobileMapService`，扩 `IDialogService.ShowActionSheetAsync` 与 `INavigator.ExitAsync`；`MapViewStatus` 移到 `MapBoard.Model`。**唯一例外**：XAML/框架实例化的对象（地图控件、`NativeDialogHost`、平台服务回调）经 `Services/CompositionRoot` 读框架容器（不保存静态字段）。并入 D83（属性表横向滚动）、D85（`DisplayCutout` 读入 + 所有布局显式 `SafeAreaEdges="None"` + 四边留白）、`Keyboard="Numeric"` 核对（设置页/属性编辑原有，无需新增）、屏幕圆角余量；删死代码 `ViewBox.cs`/`ProgressPopup`/`TrackViewViewModel`/`GpxAndFileInfo`/`TrackDetailConverter`，5 个 GBK 文件转 UTF-8。详见 [checklists/B11.md](docs/refactor/checklists/B11.md)。**桌面侧静态访问点（`AppServices` 63、`Config.Instance` 54、`FolderPaths` 52）留 B11.1。** **2026-12-03 阶段三复核**：3 个只读子代理交叉复核 26 条（去重后 21 类），修掉 18 类——框架对象取容器统一到 `CompositionRoot`（新增源码守卫）、Activity/窗口重建后服务事件重订阅、底图面板打开时重读设置（避免默认底图丢失/被清空）、`LayerQueryView` 对空 SQL 中止查询、浮条速度文案还原为 m/s + km/h、平板侧栏与右侧挖孔留白、`LoadingService` 句柄代际、`TrackServiceAdapter` 启动超时不再静默、`BeforeLoop`/`SimpleFile`/`PermissionKind` 等死代码清零、`MapViewStatus` 命名空间归位；文档修正 VM 数（12）、守卫用例数（23）与 `Keyboard="Numeric"` 口径。复核记录见 [B11 计划](docs/refactor/2026-12-B11-plan.md) §12.5。**阶段四**：全量单测 784 通过、模拟器端到端（绑定 `ours=0`、`verify-android-uibar.ps1` 通过）通过；实跑发现并修掉轨迹浮条隐藏回归（`ClosePanelCore` 对未打开面板不启动关闭动画），记录见计划 §12.6。

## 4. 各批实测记录（原 §9 正文）

- **2026-12-01**：`dotnet build MapBoard.UI -c Debug`（SDK 10.0.400 接管，restore 约 3 分钟）——**失败**，2 个错误：`CS9273`（`field` 是 C# 14 关键字）+ 由此引发的 `CS1061`。779 个警告。
- **2026-12-01**：`dotnet build MapBoard.UI -c Debug -p:LangVersion=12`——**成功**，0 错误 / 780 警告，增量 10.5 秒；产物 `Generation/Debug/MapBoard.exe`（933 个文件、731 MB）。
- **2026-12-01**：在临时 worktree 里构建 `origin/dev @ 6359ac6`（net10，无任何参数覆盖）——**成功**，0 错误 / 324 警告，43 秒。**dev 线在本机可直接构建，可作为改造起点。** 新出现的漏洞告警：`SixLabors.ImageSharp 3.1.12`（高/中）、`SQLitePCLRaw.lib.e_sqlite3 2.1.11`（高）。
- 警告里值得注意的：`Magick.NET-Q8-AnyCPU 14.9.1` 有多条已知漏洞告警（NU1901/1902/1903，含“高”）；`EditorHelper.cs` 有不可达代码（CS0162）；`QueryFeaturesDialog` 的 `field` 写法（dev 已修）。
- **未验证**：程序实际启动（会弹 GUI 窗口，没在你的桌面上跑）；Release/发布流程、APK、MSIX 均未实测。
- **2026-12-01**：从 `origin/dev @ 6359ac6` 切出 `refactor/v2` 分支，首次提交纳入本文件、重构总规划与盘点底账。当前基线全部工程已是 net10；`dotnet build MapBoard.UI -c Debug` 在该分支可直接成功（不需要 `-p:LangVersion=12`）。
- **2026-12-01（B0）**：新增 `MapBoard.Tests`（xUnit 2.9.3 / `net10.0` / 单线程）与 4 个脚本（`verify` / `prepare-testenv` / `restore-testdata` / `measure-baseline`）。`scripts\verify.ps1` 现为“强制重新编译 + 只统计本工程警告 + 排除 NU*”的口径，基线稳定可复现：Core 10 / UI 10 / Tests 4，其余工程 0；11 个工程通过、`MapBoard.MAUI` 因缺 workload 跳过。
- **2026-12-01（B0）**：单元测试 47 条全绿（含 ArcGIS 宿主探针：`MapPoint` 构造与 `GeometryEngine.Project` 在普通 net10.0 测试宿主可用，因此后续批次可以给几何相关逻辑写自动化测试）。当时的 Low 完整性标签问题与解决见下一条。
- **2026-12-01（B0）**：本机环境缺陷与修复——`C:\Users\autod\Documents\GitHub` 及仓库根目录曾带 Low 完整性标签（S-1-16-4096），其下新建文件继承 Low，导致 ① `dotnet test` 的 testhost 打开父进程句柄失败、报 `Win32Exception (5): 拒绝访问`；② 从工作区直接启动的 exe 是 Low 进程（历史上 Tauri/边缘场景因此崩过）。**已用管理员权限执行 `icacls <目录> /setintegritylevel (OI)(CI)medium` 修复**（GitHub 与 MapBoard 两个根各一次；注意自写 P/Invoke `SetNamedSecurityInfoW` 会返回成功但静默无效，别用那套）。修复后 `dotnet test MapBoard.Tests` 原地 47 条全绿。若复发：重复同样 icacls 命令、删掉 `bin/obj/Generation` 让产物重新生成；应急跑法是把测试输出复制到 `C:\Running\` 再 `dotnet vstest`。
- **2026-12-01（B0）**：性能基线首次落盘（`docs\refactor\baseline-perf.json`，每项 3 次取中位数）：冷启动到就绪 **1578 ms**、带 129 MB 工程启动到就绪 **1702 ms**、关闭到进程退出 **779 / 1026 ms**（分别对应空工程 / 带工程）。测法见 `scripts\measure-baseline.ps1`：进程创建 → 日志出现锚点；关闭走 WM_CLOSE（主窗口上可能有“部分底图加载失败”模态框，需给所有顶层窗口发关闭消息）。真实 `%LocalAppData%\MapBoard` 时间戳未变。
- **2026-12-01（UI 自动化批次，B0 之后）**：新增 `MapBoard.UiTests`（FlaUI.UIA3 5.0.0 / `net10.0-windows10.0.19041` / 串行）与 `scripts\verify-ui.ps1`、`verify.ps1 -IncludeUi`。9 条用例全绿（连续两轮，各约 1~1.5 分钟，无残留进程）：启动主窗口与标题、无致命提示框、便携路径与性能锚点日志、就绪 <20 s、关闭 <10 s、单实例、D02/D23 的隔离提示与文件（含二次启动）、命令行 `.mbmpkg` 缺失时的报错路径。真实数据目录按整棵树（文件数 + 最大写入时间 + 总字节）前后比对，未变化。
- **2026-12-01（UI 自动化批次）**：实测确认 ① UIA 能完整驱动该程序（主窗口 215 个子元素，工具栏/图层树/设置窗口均可读可点）；② `MapBoard.exe` 的提示框是 ModernWpf `ContentDialog`，渲染在**主窗口内部**，不是独立顶层窗口——从顶层窗口枚举永远看不到；③ 发现并修复 **D53**：`ShowLoadErrorsAsync` 在 `InitializeAsync` 里调用 `CommonDialog.ShowErrorDialogAsync` 会永久挂起（`ContentDialog` 尚无宿主），且 `CommonDialog.ShowAsync` 的静态 `CurrentDialog` 串行队列会把后续提示全堵死。三处同类调用点（启动加载错误、构造函数里的扩展加载失败、`.mbmpkg` 文件关联的询问与报错）全部改到 `ContentRendered` 之后显示，提示恢复正常。
- **2026-12-01（UI 自动化批次）**：UI 自动化的能力边界——地图渲染内容（ArcGIS 原生渲染）、鼠标拖拽绘制/捕捉、像素级外观均不可断言，保留手测；B0 遗留的 5 项手测里，D02/D23 的提示部分已转自动化，剩 4 项仍需手测。
- **2026-12-01（B1）**：加根 `global.json` 锁 SDK `10.0.400`（`latestPatch`），仓库内 `dotnet --version` 恒为 10.0.400；`dotnet workload install maui-android` 成功（清单 10.0.110），实测**不弹 UAC**。
- **2026-12-01（B1）**：本机 `.NET` 到 `dl.google.com` 的 TLS 握手失败（`XAIAD7000`），`-t:InstallAndroidDependencies` 用不了；改 `curl` 直连下官方 zip 手工装 Android SDK（`C:\Android\sdk`），构建时 `Xamarin.Build.Download` 缺的 `.aar` 同样用 curl 补到 `%LocalAppData%\XamarinBuildDownloadCache\`。补齐后 `dotnet build MapBoard.MAUI -f net10.0-android -c Debug` **通过**；`verify.ps1` 13 个工程全部通过、0 跳过（MAUI 170 警告已入基线）。
- **2026-12-01（B1）**：Esri 四个包升 `200.8.3`——`MapBoard.UI` Debug 构建 0 错误，`verify-ui.ps1` 9/9 通过（1 分 23 秒），真实数据目录未变。依赖：`Magick.NET 15.1.1`、`SQLitePCLRaw 2.1.14` 升级，UI 项目 vulnerable 扫描除 `ImageSharp 3.1.12` 外无高危项；**ImageSharp 停在 3.1.12**（3.2+ 无许可证密钥时 Release 构建直接 error），6 条漏洞登记理由，B2 换 SkiaSharp。
- **2026-12-01（B1）**：绑定错误基线落盘（`docs\refactor\baseline-bindings.json`）：启动+主窗口路径 `Warning=0 / Error=6`，6 条全来自 `ColorPicker.xaml:296` 的 Brush 双向绑定（已登记 D56）。性能基线复测（Esri 200.8.3 后）：冷启动 1562 ms / 关闭 791 ms、带 129 MB 工程 1795 ms / 1056 ms，均在 B0 值 ±10% 内。
- **2026-12-01（B1）**：`MapBoard.Tests` 补特征测试（坐标转换、GPX 序列化、瓦片换算、字段类型兼容、SQL 拼接等），测试代码标识符统一改英文；过程中登记 D54（境外坐标仍纠偏）、D55（多轨 GPX 只读第一条）、D56（ColorPicker 绑定错误）。
- **2026-12-01（B2）**：功能裁剪与清理。删三维（7 文件 1,515 行 + 约 17 处引用）、瓦片下载拼接器（15 文件 + 测试 + README 截图）、GPX 工具箱二维化（删 5 文件 1,710 行，`GpxMapView : MapView`）；死代码/死资源/死配置清理约 1,100 行（`CacheableWebTiledLayer` 删除后 D15/D32/D43 销号）；功能级裁剪：带样式 GeoJSON、安卓 GeoShare（含三个工程）、安卓码表、`Platforms/iOS|MacCatalyst|Tizen`；`ImageSharp → 平台钩子`、移除 `EmbedIO`/`akgul.Maui.DataGrid`/`Microsoft.CSharp` 与 UI 三条冗余直引；Histories 加 20 条上限并修“撤销会写回历史”；要素批量删除外包地理数据库事务、`layers.json` 只对持久化属性落盘并改原子写（D33/D57）；`layers.json` 写盘不再被 `NumberOfFeatures` 触发。缺陷：D19（GPX 缺时间/点数不足降级为 NaN）、D55（多轨与 trk 子元素）、D56（ColorPicker 双向绑定）、D46 修复；新增 D57、D58（自定义捕捉死代码与承诺变更）。构建：桌面 0 错误，MAUI 安卓 0 错误（需 `JAVA_HOME=C:\Android\jdk\jdk-21.0.2`），`MapBoard.Tests` 相关用例 44 条通过。**未做**：1/100/1000 要素删除耗时基线（副本手测未跑）；安卓真机手测（无设备）。
- **2026-12-01（B3）**：EGIS 内化。新增 `MapBoard.Core/IO/Formats/ShapefileSkeletonWriter.cs`（约 240 行，纯托管写空骨架 `.shp/.shx/.dbf` + `.prj/.cpg`，同步方法，不读回、不写要素）；`Shapefile.cs` 改为调用它，同时删掉 4 个无调用者的成员（`CloneFeatureToNewShpAsync`、`CreateShapefileAsync`、`GetExistShapefiles`、`ShapefileExtensions`）与 `GetDefaultLength`，把 `UpdateExtentAsync` 的未 await 修掉（D42），`WriteDoubleBE` 按实际行为改名 `WriteDoubleLE`，抽出 `BuildExportFields` 供测试。**删除 31 个跟踪文件**：`EGIS.ShapeFileLib`、`EGIS.Projections` 两个工程（含 `geomutil_lib.dll`/`geomutil_libx64.dll`、`SRID.csv.gz`）、sln 里 2 个工程块 + `EGIS` 解决方案文件夹 + 60 行平台配置 + 2 行嵌套、Core/UI 两个 `ProjectReference`、`MainWindow.xaml.cs` 死 using。**等价性证据**：删前用旧实现采集 6 组骨架 golden（点/线/面/多点、5 种字段类型、8 字段表、10 字符字段名），新 writer 输出与旧产物**逐字节一致**；非 ASCII 字段名另有一条独立用例、不比对旧字节；唯一有意偏离是多点 `.shp/.shx` 类型字节都写 8（旧实现 `.shx` 是 1，记 D60）；新增 42 条单测（31 条纯托管字节/结构/边界 + 6 条字段整理 + 5 条 Esri round-trip，后者在测试宿主里实测可装载 ArcGIS 原生运行时并读写要素）。`verify.ps1` 8 个工程通过、0 跳过；警告基线一次性记录了 B2 以来的累计下降（B2 结束时实测已是 UI 2 / MAUI 148，旧基线未随之调低，与本批删 EGIS 无因果关系），Core 仍 10。**阶段四验证（2026-12-01）**：全量单测 **189 通过 / 0 失败 / 0 跳过**；用 QGIS 自带 GDAL 的 `ogrinfo` 校验生产导出路径产出的 4 种几何 shapefile——几何类型、字段、要素数、中文属性值、`.prj` 坐标系（EPSG:4326）均正确；期间发现并修复 **D61**（`.shx` 头包围盒未回填，导致 GDAL/QGIS 把图层范围读成 (0,0)）；`verify-ui.ps1` 10/10。**未做**：checklist B3 的 22 项 GUI/真机项 ⏳（内容见清单；其余 7 项已自动化 ✅）。

- **2026-12-01（B4）**：FzLib 核心迁移。四个工程（Model/Core/UI/MAUI）去掉对闭源 `libs/FzStandardLib.dll` 的 `<Reference>`，改引 NuGet `FzLib 3.3.6`（Apache-2.0，net8.0 资产，中央包管理）；**79 个已跟踪 `.cs` + 3 个新增**被改动，真正迁移的旧 API 只有 6 类：`Program.App`→`ApplicationInfo` 14 处、`IJsonSerializable`/`Save`/`SetIndented` 5 处、`FileSystem.GetNoDuplicateFile` 1 处、`AddOrSetValue` 1 处、`Notify`/`SetValueAndNotify`/`TimeoutAfter`/`ForEach` 67 处（其中 1 处是 `List<T>.ForEach` 实例方法；其余只换 using 到 `FzLib.Programming`）；另清 54 条随旧库消失而变死的 using。**不建兼容层**：新增 `MapBoard.Core/IO/FileNameHelper.GetNoDuplicateFile`（复刻旧语义：序号从 2 起、默认后缀 “ ({i})”、原异常文案），`Kml.cs` 改用字典索引器，两个 `Config` 各自直写 Newtonsoft。**`libs/FzStandardLib.dll` 本批不删**——`FzCoreLib.Windows`/`ModernWpf.FzExtension` 在程序集级引用它，且 `FzCoreLib.Windows` 的 `SingleInstance`（桌面单实例）内部用它的 `SimplePipe`；实测四个工程都不再引用它之后，`Generation/Debug` 里仍由 `FzCoreLib.Windows` 的依赖解析带出该 DLL，物理删除统一挪到 B5。顺带删掉 MAUI 的 `AutoMapper` 包（当初只为旧库 AOT 而加）与 GBK 文件 `AttributeTablePopup.xaml.cs` 的一行死 using。**唯一行为变更**（用户裁决 Q4=B）：设置导出的 `.mbconfig` 由单行改为缩进 JSON，导入路径不变。验证：四工程 0 错误；`MapBoard.dll`/`Core.dll`/`Model.dll` 的引用表已无 `FzStandardLib`、均含 `FzLib`（新增 `FzLibDependencyTests` 断言覆盖）；全仓旧 using / 旧 API 残留 0；新增 **14 条单测**（`FileNameHelperTests` 9 + 依赖断言 5，均已单跑通过），全量 189→203 留阶段四；`verify.ps1` 8 工程全部通过、0 跳过，警告 delta 全 0（Core 10 / MAUI 148 / UI 2），**无需重写警告基线**；MAUI 安卓构建 0 错误，APK 资产内已无 `FzStandardLib.dll`。另按复核意见修掉 `ApplicationInfo.ProgramDirectoryPath` 的尾随分隔符差异（日志与 GDAL 报错文案里 trim 掉，保证与旧库文本一致）、`LayerInfo.cs` 的 BOM 落空行、`Model.csproj` 的多余空行。**未做**：checklist B4 的 24 项 GUI/真机部分（无设备，同 B1 约束）。

- **2026-12-01（B5）**：FzLib 界面层内化 + 桌面 UI 库换 iNKORE。新建 `MapBoard.Wpf`（net10.0-windows10.0.19041、UseWPF、程序集名 `MapBoard.Wpf`，输出仍汇到 `Generation\<配置>`），从 `FzCoreLib.Windows`/`ModernWpf.FzExtension` 的 `master@224cc5b` 源码里搬入**真正被引用**的约 3,100 行（51 个 .cs/.xaml 共 3,331 行，连同 csproj 与 README 合计 53 个文件 3,402 行）：`WindowExtension`/`AnimationExtension`/`DependencyObjectExtension`/`FrameworkElementExtension`/`ColorExtension`/`AttachedProperties`(EasyTransform)/`EnumValuesExtension` + 20 个转换器（`Converters.xaml` 整字典合并，BAML 只直接用到 7 个键）+ `SmoothScrollViewerHelper`/`ItemControlHelper`(ListViewHelper)/`ZoomableBorder`/`SnakeBar`/`WindowOwner` + CommonDialog 家族（`CommonDialog`/`DialogItem`/Input/SelectItem/CheckBox/DetailText/`ProgressRingOverlay`）+ `Theme` + `UnhandledException`/`FileFormatAssociationUtility`。**不搬**（元数据 + BAML 双证零引用）：`Device/*` 10 个（HotKey/KeyboardHook/…，连带 ControlzEx）、`IO/*` 4 个、`Program` 3 个（ConfigurationHelper/TrayIcon/Startup）、`WPF` 6 个、`Controls` 4 个（WindowBase/UserControlBase/DialogWindowBase/PanelExport——我们自己的同名类在 `MapBoard.UI.UI` 里，与 DLL 无关）、`Properties/*.Designer`。**`SingleInstance` 没照搬**：只保留互斥量语义，自写 40 行命名互斥量（`Local\` 作用域，崩溃不留残留），彻底切断 `SimplePipe`→`FzStandardLib` 的运行时依赖。**UI 库换代**：`Directory.Packages.props` 删 `ModernWpfUI 0.9.6`、加 `iNKORE.UI.WPF.Modern 0.10.2.1`（依赖 `iNKORE.UI.WPF 1.2.8`）；32 个 XAML 的 `ui:` xmlns 换 `http://schemas.inkore.net/lib/ui/wpf/modern`；**`SimpleStackPanel` 不在 Modern 程序集里**，改用 `ikw:` 前缀指向 `http://schemas.inkore.net/lib/ui/wpf`（18 个文件）；`WindowHelper` 在 `...Controls.Helpers`、`MessageBox` 与 `System.Windows.MessageBox` 同名冲突需全限定；`Controls.ContentDialog` 这类靠祖先命名空间解析的写法改名后必须显式 `using iNKORE.UI.WPF.Modern.Controls`。**删除**：`libs/` 5 个 DLL + 目录 + sln 的 `libs` 解决方案文件夹；重编后 `Generation/Debug` 里 `FzCoreLib.Windows`/`ModernWpf.FzExtension`/`FzStandardLib`/`ModernWpf` 全部消失（此前是陈旧产物，删掉即不再生成）。**缺陷**：修 **D10**（扩展加载失败从空 catch 改为 `AppLogging.LogError`，界面行为不变）与 **D62**（`CommonDialog.ShowAsync` 用 `try/finally` 清 `CurrentDialog`，单个对话框抛异常不再让后续提示永久卡死）。**测试工程 TFM 变更**：`MapBoard.Tests` 由 `net10.0` 改为 `net10.0-windows10.0.19041` + `UseWPF` 并引用 `MapBoard.Wpf`（否则测不到界面层类型），仍单线程；新增 **51 条单测**（转换器语义/对话框条目/单实例互斥量/文件关联（测试专用 id）/依赖断言）。验证：`dotnet build MapBoard.UI` 0 错误 0 警告；`verify.ps1` 9 个工程通过（新增 `MapBoard.Wpf`）警告 delta 全 0；`verify-smoke.ps1` 五步通过（截图 + 数据库时间戳）；`verify-ui.ps1` 10/10；全量单测通过。**目视验证**：用仓库外的临时宿主程序把对话框家族逐个弹出来截了 14 张图（`C:\Running\b5-dialogs\shots\`），另用 UIA 在真实副本里点开设置面板与“新建图层”截图确认 iNKORE 渲染正常。**未做**：checklist B5 的 ⏳ 项（蛇条/滚动/缩放/主题/文件关联等，详见清单；无设备，同 B1 约束）。

- **2026-12-02（B6）**：MVVM 基础设施 + 共享层 + 8 个样板对话框（新建 `MapBoard.Presentation` 与 DI；Core/Model 去 Fody，116 属性改 `SetProperty`；修 D09~D64 中的 12 条缺陷与复核 11 处；新增 110 条单测 254→364）。详见 [checklists/B6.md](docs/refactor/checklists/B6.md)。

- **2026-12-02（B7）**：地图交互门面化（`IMapInteractionService` + `IMapViewRegistry` 弱引用；两个 MapView 加 `Teardown()`；瓦片缓存池化、刷盘循环可取消、`HttpClient` 共享；6 处读 ArcGIS 的 `Task.Run` 回 UI 线程；修 D08/D14/D27/D28/D34/D35，新增 D65）。验证：19 条相关单测、`verify.ps1`、`verify-ui.ps1` 10/10；14 条快捷键人工回归与 L8 并入 B8 清单。

- **2026-12-02（B8）**：MVVM 迁移（对话框与工具）。18 个视图迁 VM（SettingDialog 移 B9）；门面补齐绘制/编辑/选择/缩放所需能力；新增 4 个专用服务；修 D13/D39/D49 与 D66~D73，复核又修 15 处；单测 +13。详见 [checklists/B8.md](docs/refactor/checklists/B8.md)。

- **2026-12-02（B9）**：MVVM 迁移（面板与主窗口）+ Fody 清零。最后 6 个视图迁 VM（设置页、底图面板、图层列表、图层设置、侧栏、主窗口），`SplashWindow`/`App` 不迁；**全仓 Fody 清零**；`Config` 搬到 `Presentation` 并实现 `ISettingsService`，XAML 24 处 `x:Static Config.Instance` 清零；新增 `INavigator`/`IMapFileService`/`IBaseLayerService`/`ITileCacheService`；修 D25/D29/D36/D47/D63/D74 与 D75/D76（D29 改用 `MapBoard.Wpf.Imaging.BitmapSourceHelper`）；规模 96 个改动条目，单测 395→508。开发委托 7 个子代理，合并/编译/测试由主代理独占；人工手测留阶段四。详见 [checklists/B9.md](docs/refactor/checklists/B9.md)。

- **2026-12-02（B10）**：安卓接入共享层（MAUI `Config` 改名 `MobileConfig`、`PopupMenu` 按 v2 API 重写、绑定失败采集走 `BindingDiagnostics.BindingFailed` + `-p:EnableDiagnostics=true`），修 D22/D51；真机启动/菜单/深色与绑定 `ours=0` 通过。详见 [checklists/B10.md](docs/refactor/checklists/B10.md)。
- **2026-12-02（B10.1）**：安卓原生界面外壳、列表控件迁移与稳定性。菜单换 `Android.Widget.PopupMenu`（带标题走 Material 列表对话框）、进度提示换原生不可取消对话框、四个表单弹窗改由 `NativeDialogHost` 承载；5 个 XAML Popup 与共享层菜单契约/定位算法及 17 条单测全删。6 个 `ListView` + 1 个 `TableView` 换 `CollectionView`，图层面板改 `IsGrouped` 原生分组（规则下沉 `LayerGrouping`）。页面与各 Layout 加 `SafeAreaEdges="None"`（当时漏了 `MapPage` 里包地图的那层，B10.2 补上）。修 5 条必修崩溃 + 退出方式（`ExitApp`）+ 崩溃日志 60 秒节流 + GPX 列表刷新。验证：MAUI 0 错误、19 条单测与 21 条分类器全绿、真机截图；全量单测与 `verify.ps1` 留阶段四；属性表横向滚动（D83）未做。详见 [checklists/B10.1.md](docs/refactor/checklists/B10.1.md)。

- **2026-12-03（B10.2）**：安卓状态栏与 edge-to-edge 收尾。探针（页面染洋红、窗口染青、栏色染绿，一次构建）判定色带来自页面背景：`MapPage.xaml` 里包 `MainMapView` 的 Grid 漏写 `SafeAreaEdges="None"`，MAUI 10 按默认 `Container` 补了 136px 顶部内边距、把地图顶下去。修复为该 Grid 显式 `None`，地图从 y=0 铺到状态栏后（未降级成自绘色块）。新增 `scripts/verify-android-uibar.ps1`（平移前后对比状态栏区域：正向 97.8% / 负向对照 0.0%）与 `MauiSafeAreaTests`（11 条 XAML 结构守卫，含容器清单一致性）。模拟器（API 36 / x86_64）实测深/浅主题、竖/横屏、横屏左侧 136px 挖孔、底栏逐像素无回归；复查又修掉侧栏顶部双倍留白（D84，304px→168px）并用 98 MB 真实地图包（11 图层）冒烟；真机目视 ⏳。D78 销号。

- **2026-12-03（B11.1）**：桌面三类静态访问点清零（`AppServices`/`Config.Instance`/`FolderPaths` 全删，改构造注入、`Config.Load` 与 `IFolderPaths`，新增 `DesktopStaticStateTests` 整词守卫）；修 D86（紧凑 GPX 元数据）并登记 D87/D88；阶段四修 D89（设置页只读属性双向绑定崩溃）。全量单测 818、`verify.ps1` 10/10、`verify-ui` 13/13、桌面与安卓端到端通过。详见 [B11.1 计划](docs/refactor/2026-12-B11.1-plan.md) 与 [checklist](docs/refactor/checklists/B11.1.md)。
- **2026-12-03~04（B13 安卓真机补测与收口）**：真机小米平板 6 Pro + AVD API36 补测安卓遗留项。修 **D91**（无 GPS provider：轨迹/定位硬编码 GpsProvider，改为多提供者兜底（三路同时注册）、定位逐个直接请求、GNSS 注册失败降级，单测 9 条）、**D92**（查询 Picker 把 null 写回枚举；改可空属性、忽略 null 写回，SQL 兜底为“且”）、**D93**（清空数字框 `""` 写回可空数值失败，加空串转换器）；轨迹启动失败改 `Faulted` 快失败，避免 15 秒后误报超时；诊断明细补 `target=`。图层面板收口：行高 40dp、组间距、开态把手 `#14532D`（handler 按 IsToggled 设置）。Release 同证书原地替换平板正式包并导入 27 图层（旧包备份 `C:\Running\android-test\installed-release.apk`；当前包不含把手最终修复，待重出）。验证：全量单测 854（阶段四最终代码）、`verify.ps1` 10/10、模拟器绑定 `ours=0`、GPS 轨迹落盘、Release 空底图 2.65% / 27 图层 33.7% janky。未验：B10-C2/C7/C8/D4、B10.1-C3/B5/G5、继续上次续写、D91 真机复验、uibar（模拟器无外网）、图层性能、Release 最终重出。详见 [B13 计划](docs/refactor/2026-12-B13-plan.md)、[报告](docs/refactor/2026-12-android-device-test-report.md)。
- **2026-12-03（B12）**：发布收尾。版本号统一为 `2026.12.5`（根 `Directory.Build.props` 单源，`VersionConsistencyTests` 守护 4 处）；`installer.nsi` 重写（UTF-8/BOM、安装源 `WPF_Contained`、`RequestExecutionLevel admin`、完成页 `.exe`、VC++ 检测、lzma）由 `build.ps1` 出安装包（解包校验与解包产物启动冒烟通过；**安装/卸载实机测试用户裁决跳过，2026-12-03**）；**移除 MSIX**（`MapBoard.Package` 工程、54 个文件、sln 条目删除）；删除过期 `操作说明文档.docx`；README 重写 + [依赖漏洞审计](docs/refactor/2026-12-dependency-audit.md)。**用户裁决不做**：不合并 dev/master、不打 tag、keystore 与明文口令维持现状、不建 CHANGELOG。详见 [B12 计划](docs/refactor/2026-12-B12-plan.md) 与 [checklist](docs/refactor/checklists/B12.md)。**阶段四（2026-12-03）**：全量单测 843 通过、`verify.ps1` 10/10、`verify-ui` 13/13、`build.ps1 -NoPause` 完整发布链通过（四变体 + 安装包 128.4 MB、FileVersion=2026.12.5）、解包产物与三个变体启动冒烟 exit 0；安装/卸载实测用户裁决跳过。

## 5. 文档与脚本索引（原 §10 末三条）

- `.editorconfig` 目前只关了两个诊断（CS0168、CA1416），没有代码风格约束；不要在没有约定的情况下大规模引入格式化提交。
- 文档索引：`README.md`（简介、运行环境、构建/发布与现状）、`日志.md`（2018–2025 的开发日记，307 个日期，**不是 changelog**）、`docs/refactor/`（本轮重构规划、底账与 [依赖漏洞审计](docs/refactor/2026-12-dependency-audit.md)）、`docs/refactor/checklists/`（每批手测清单）。过期手册 `操作说明文档.docx` 已在 B12 删除。
- 脚本索引：`scripts\verify.ps1`（验收唯一入口，`-SkipAndroid` 可跳过安卓、`-UpdateBaseline` 重建警告基线、`-IncludeUi` 追加 UI 冒烟）、`scripts\verify-ui.ps1`（UI 自动化冒烟，独立跑）、`scripts\verify-smoke.ps1`（五步冒烟自动化）、`scripts\prepare-testenv.ps1` / `scripts\restore-testdata.ps1`（手测副本）、`scripts\measure-baseline.ps1`（性能基线）、`scripts\collect-bindings.ps1`（桌面绑定错误基数）、`scripts\collect-bindings-android.ps1`（安卓真机绑定失败汇总，要求 ours=0）、`scripts\verify-android-uibar.ps1`（安卓状态栏/导航条像素断言，无设备时明确报错；其 adb 辅助函数与 `collect-bindings-android.ps1` 有重复，后续批次统一、以新版为准）、`scripts\install-android-deps.ps1`（安卓工具链）、`scripts\verify-android-native.ps1`（安卓原生 Kotlin 工程验收：单测 + assembleDebug + lint）。本机所有 `.ps1` 必须存成 **UTF-8 带 BOM**（PowerShell 5.1 会按 GBK 解码无 BOM 文件）。
