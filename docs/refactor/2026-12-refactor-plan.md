# MapBoard 重构总规划

> 状态：阶段一产出，阶段三复核收敛后按最终决策修订（2026-12-01）。待闸门3 确认。
> 基线：`origin/dev @ 6359ac6`。配套底账：[2026-12-baseline-inventory.md](2026-12-baseline-inventory.md)
> 本文件只定方向、目标与批次边界；每批开工时再产出该批的细化计划。

---

## 1. 目标与成功标准

### 1.1 本次重构要达成的七件事

| # | 目标 | 说明 |
|---|---|---|
| 1 | 修问题 | 50 条缺陷已落台账（去重后 49 条：8 P0 / 16 P1 / 18 P2 / 7 P3），按批修完并登记 |
| 2 | 完全 MVVM | CommunityToolkit.Mvvm；去掉全仓 PropertyChanged.Fody（桌面、Core/Model、安卓） |
| 3 | 解决性能问题 | 本轮不做性能专项；只修台账里属正确性/生命周期的缺陷，并保证不引入明显退化 |
| 4 | 功能收缩 | 去掉全部三维；去掉瓦片下载拼接器；GPX 工具箱改二维并精简（删留清单见底账 C 节） |
| 5 | 去二进制依赖 | 只保留 NuGet `FzLib` 一个 FzLib 依赖；`FzCoreLib.Windows`、`ModernWpf.FzExtension` 内化为 `MapBoard.*` 源码；桌面 UI 库换 NuGet `iNKORE.UI.WPF.Modern`（见 §3.1 追加决策） |
| 6 | 去 EGIS 依赖 | 取有用源码内化到 MapBoard（实际只用到 Shapefile 写入），删除 EGIS 两个工程与 `geomutil_lib` 原生 DLL |
| 7 | 安卓端同等要求 | 完全 MVVM、去旧 FzLib 依赖、复用共享代码、修 Popup 等已知问题；.NET 目标与桌面统一 |

### 1.2 验收标准（整轮结束时可客观判定）

- `libs/` 目录与 `EGIS.*` 两个工程删除；仓库内不再有 `geomutil_lib*.dll`；FzLib 相关二进制只剩 NuGet `FzLib` 包。（**EGIS 部分已在 B3 完成**：两工程与原生 DLL 均已删除；**FzLib 核心已在 B4 完成**：我们的代码不再直接引用 `FzStandardLib`，`libs/` 目录的物理删除统一在 B5 一次删 5 个）
- 桌面 UI 库只依赖 NuGet `iNKORE.UI.WPF.Modern`：不再引用 `ModernWpfUI` 包，也没有 `ModernWpf.FzExtension` 二进制。
- 全仓 0 个 `FodyWeavers.xml`、0 条 Fody 包引用；底账 B 节白名单内视图全部有 ViewModel。
- **全部工程统一 .NET 10**：共享库 `net10.0`、桌面 `net10.0-windows10.0.19041`、安卓 `net10.0-android`；`verify.ps1` 全绿（解决方案内所有可构建工程；`MapBoard.Package` wapproj 已于 B12 按用户裁决删除）。
- 缺陷台账：P0 全关、P1 全关；P2/P3 中标注“本轮修”或“随批处理（Bx）”的全关；标注“本轮不修”的登记理由后保留。
- 数据：三类样本（旧 Shapefile 工程 / 当前 MGDB 工程 / 坏包）——旧工程“打开 + 字段级比对”通过（比对：图层名与顺序、字段名与类型、几何类型、样式与符号、定义查询、坐标系）；坏包判定是“不破坏现有工程且给出明确错误”。
- Shapefile 导入导出 round-trip 与 EGIS 内化前逐字段一致（字段名、类型、几何、坐标系）。
- 绑定错误：B1 记录全量基数；各批只要求本批改动过的视图计数 = 0；终版全量 = 0。
- 性能不退化：①启动到可交互（`Start-Process`→主窗口 `IsReady`）；②打开 129 MB 样本工程（菜单确认→导入完成提示）；③关窗到进程退出耗时（≤10 秒，未退出判失败并记录前后内存/句柄/线程）。三项均 3 次取中位数，`scripts/measure-baseline.ps1` 统一测，数值越小越好；终版不劣于 B1 记录值（±10% 抖动）。
- 三维与瓦片下载器零残留入口；GPX 工具箱按底账 C 节保留清单逐项通过。
- 安卓：APK 可构建、可安装（模拟器或真机），核心地图/轨迹流程通过手测，Popup 问题有台账条目与验证步骤。
- 发布：桌面安装包在用户机可运行（运行时依赖方案已落地）、APK 可出、五处版本号统一、仓库工作区无明文口令。

---

## 2. 已定决策（含闸门3 后你最终拍板的四条）

| 决策 | 取值 | 依据/备注 |
|---|---|---|
| 基线 | 从 `origin/dev` 新建 `refactor/v2`，不合 master、不 push 直到授权 | 你的指示 |
| .NET 版本 | **全部工程 .NET 10**；SDK 用 `10.0.400`（根 `global.json` 锁死） | 你的最终决定：不做 .NET 11、不做双 SDK；桌面与安卓同一条线 |
| 桌面目标框架 | `net10.0-windows10.0.19041.0` | 同上 |
| 安卓目标框架 | `net10.0-android` + MAUI 10；CommunityToolkit.Maui 版本与是否升 16 由 B10 决定（升 16 需同批把 `Microsoft.Maui.Controls` 升到 ≥10.0.90） | 同上；Esri 200.8 资产 = net9.0-android35 可被 net10 应用引用 |
| 地图引擎 | Esri ArcGIS Runtime **200.8.3**（仅补丁升级）；不升 300.x | 300.x 要求 Win11 23H2+；授权/水印不考虑 |
| 数据格式 | 不改：`layers.geodatabase`、`layers.json`、`.mbmpkg/.mblpkg` 结构原样 | 只增强兼容校验与迁移测试 |
| UI 框架 | 桌面 WPF + **`iNKORE.UI.WPF.Modern 0.10.2.1`**（替换 ModernWpf 0.9.6）；安卓 MAUI | WPF 框架与安卓不变；UI 库换 iNKORE，随 B5 内化一次完成，理由见 §3.1（2026-12-01 追加决策） |
| FzLib 核心 | NuGet `FzLib` **3.3.6**（= `master_v3` 稳定版） | 你已确认；**B4 已落地**（Apache-2.0，net8.0 资产） |
| FzLib 界面层 | `FzCoreLib.Windows`/`ModernWpf.FzExtension` 源码取自 `master@224cc5b`，落入新工程 `MapBoard.Wpf`，命名空间 `MapBoard.Wpf.*` | 2024 年已删除这两个工程；选 224cc5b 因与现有 DLL 行为一致 |
| EGIS | **A 已定，B3 已执行**：自写骨架 writer（内置 4 种几何类型的空 `.shp/.shx` 模板 + 按字段表生成 `.dbf` 头，实际约 240 行，不搬 LGPL 源码），旧产物 golden 逐字节对照 | 你的裁决；实测 EGIS 仅用于建空 shp 骨架，要素由 Esri 写入；实现见 `MapBoard.Core/IO/Formats/ShapefileSkeletonWriter.cs` |
| 新增工程 | `MapBoard.Presentation`（net10.0 共享层）、`MapBoard.Wpf`（net10.0-windows 内化 WPF 层） | 你已确认 |
| MVVM | CommunityToolkit.Mvvm；Fody 全仓移除（含 Core/Model） | 你的指示 |
| 性能 | 不做专项优化、不设优化指标；只做不退化约束 | 你的答复 |
| 测试 | `MapBoard.Tests`（xUnit，net10.0，单线程），按底账清单补全 | 你的答复 |
| 流程 | 每批一次完整五阶段 + **独立 commit**；**不打 tag、不做 git bundle** | 你的最终决定 |
| 文档入库 | 计划与 AGENTS.md 在 **B0 首次提交**入库 | 复核后调整 |

---

## 3. 技术方向

### 3.1 FzLib 一分为二

事实（DLL 反射 + FzLib 仓库逐分支核对）：

- 三个 DLL 共约 477 处调用、约 100 个文件：`FzStandardLib` 只用到 8 个类型；`FzCoreLib.Windows` 227 处里 214 处是 WPF 类型；`ModernWpf.FzExtension` 几乎只有 CommonDialog 家族。
- `FzLib` 核心：`master_v3` = **3.3.6**（稳定，NuGet 已发布）；`dev` = 3.4.0-rc.3。v3 API 有破坏性改名（`Program.App`→`ApplicationInfo`、`INotifyPropertyChangedExtension`→`NotifyPropertyChangedExtensions` 等）。
- 完整 WPF 层源码：`master` tip 与 `master@224cc5b` 都带（约 42 个 WPF 源文件），差异只在异常捕捉重构与 `WindowExtension` 2 行；选 224cc5b 是为与现有 DLL 行为一致。`master_v2` 的 `FzLib.Windows` 只剩 Device/IO/Program。

**做法**：

1. **核心**：`PackageReference` `FzLib` 3.3.6；迁移约 84~86 处调用到 v3 API（桌面、Core/Model、MAUI —— MAUI 只有 35 处/13 个文件，`Notify`/`SetValueAndNotify` 签名与旧库逐位相同，以补 `using FzLib.Programming;` 为主、调用文本不改）。v3 已删的 `DataStorage.Serialization` 与 `DataAnalysis` 由 `MapBoard.*` 小工具替代：`IJsonSerializable` + `Save` + `SetIndented`（约 20 行，Config 在用）、`DictionaryExtension.AddOrSetValue`、`FileSystem.GetNoDuplicateFile`；`DataAnalysis` 两处与 `SimplePipe` 两处均为死引用，直接删。共享层禁止依赖 `ApplicationInfo`/`StartupManager`。
2. **界面层**：新工程 `MapBoard.Wpf`（net10.0-windows）。只搬用到的类型（约 3000 行；两个工程合计 4784 行 C# + 267 行 XAML）：WindowExtension/AnimationExtension/SnakeBar/SmoothScrollViewerHelper/ZoomableBorder/Converters/MarkupExtensions/WindowOwner/PanelExport/ColorExtension + CommonDialog 家族 + ProgressRingOverlay + Theme；`Program`（SingleInstance/文件关联/异常捕获）优先用 FzLib v3 API，v3 缺失的从 `master_v2:FzLib.Windows` 取。**先建空工程编译通过再搬**。连带依赖：去掉 ControlzEx/COM/CsvHelper 27（零引用）；`System.Drawing` 用项目现有 `System.Drawing.Common 10.0.7`；UI 库不再对齐 ModernWpf 0.9.6，而是整体换 `iNKORE.UI.WPF.Modern 0.10.2.1`（见本节末“UI 库替换”）。
3. 更新 47 处 XAML 的 `assembly=` 引用（30 个文件）与 2 处 pack URI；附 Apache-2.0 LICENSE 与来源说明。

**UI 库替换（2026-12-01 追加决策）**：界面层内化的目标库不是 ModernWpf 0.9.6，而是 **`iNKORE.UI.WPF.Modern 0.10.2.1`**（ModernWpf 的 fork、Fluent 2 版本；类名与资源名一一对应，实质是命名空间根与 xmlns 的迁移）。理由是硬依赖：`ModernWpf.FzExtension.dll` 编译时绑定 ModernWpf 程序集，不把 CommonDialog 家族源码化就删不掉 ModernWpf——**换库与内化是同一件事，必须在 B5 一次做完**，既不能提前（B4 结束时 DLL 还在），也不能推后（B6 起逐个视图 MVVM 化，再换等于同一批界面做两遍回归）。

- 迁移面（2026-12-01 实测校正）：41 个 UI XAML 中 **32 个**带 `xmlns:ui="http://schemas.modernwpf.com/2019"`，改为 `http://schemas.inkore.net/lib/ui/wpf/modern`；手写代码共 50 行 `using ModernWpf*`——其中 35 行是 `using ModernWpf.FzExtension*`（31 行 CommonDialog + 4 行 FzExtension，随内化改为 `MapBoard.Wpf.*`），其余 15 行改为 `iNKORE.UI.WPF.Modern.*`；`App.xaml` 的 `ThemeResources`/`XamlControlsResources` 同名沿用；XAML 里用到的 `SimpleStackPanel`/`ControlHelper`/`FlyoutService`/`SplitButton`/`NumberBox`/`WindowHelper`/`TitleBarButton`/`UserControlBase`/`ProgressRing` 等类型 iNKORE 全部保留。
- 工程细节：包 TFM 最高 `net6.0-windows10.0.18362`，可用于 `net10.0-windows10.0.19041`；会多带依赖包 `iNKORE.UI.WPF 1.2.8`；包只给 licenseUrl、无 SPDX 表达式，B5 计划阶段核一眼。
- 参照实现：RemoteFFmpegGUI 的 `Inkore.Extension` 已有 iNKORE 版 CommonDialog 家族（`CommonDialog.cs` + Input/SelectItem/CheckBox/DetailText 对话框 + `ProgressRingOverlay` + `Resources.xaml`），可对照移植；但它是子集（缺 `ShowDoubleInputDialogAsync`/`ShowIntInputDialogAsync` 等），缺的部分按 FzExtension `master@224cc5b` 源码补，不能直接拷。

**B4 执行结果（2026-12-01）**：

- 四个工程（Model/Core/UI/MAUI）改为 `PackageReference FzLib 3.3.6`，删掉 `<Reference Include="FzStandardLib">`；`libs/FzStandardLib.dll` **文件保留**（`FzCoreLib.Windows`/`ModernWpf.FzExtension` 的程序集级运行时依赖，B5 一起删）。
- 迁移面（反射 + 探针编译确定，无隐藏缺口）：`Program.App`→`ApplicationInfo` 14 处、序列化 5 处、`GetNoDuplicateFile` 1 处、`AddOrSetValue` 1 处、`Notify`/`SetValueAndNotify`/`TimeoutAfter`/`ForEach` 共 67 处（其中 1 处是 `List<T>.ForEach` 实例方法，只换 using）；另清 54 条死 using。合计 79 个已跟踪 `.cs` + 3 个新增。
- 三个最小本地实现替代 v3 已删能力：`MapBoard.Core/IO/FileNameHelper.GetNoDuplicateFile`、字典索引器、两个 Config 直写 Newtonsoft；**不建兼容层**。导出设置 `.mbconfig` 按用户裁决（Q4=B）改为缩进 JSON——**本批唯一行为变更**。
- MAUI 的 `AutoMapper` 包（当初只为旧库 AOT 而加）连同一条死 using 一并删除。
- 验证：四工程 0 错误；`MapBoard.dll`/`Core.dll`/`Model.dll` 引用表无 `FzStandardLib`、含 `FzLib`；全仓旧 using/旧 API 残留 0；新增 14 条单测（文件名去重 9 + 依赖断言 5）。
- 详见 [B4 计划](2026-12-B4-plan.md)、[B4 手测清单](checklists/B4.md)。

### 3.2 EGIS 内化（实际只涉及 Shapefile 骨架创建）· **已完成（B3，2026-12-01）**

事实：

- 全仓对 EGIS 的**实际使用**只有一处：`MapBoard.Core/IO/Formats/Shapefile.cs` 的 `CreateEgisShapefileAsync` 用 `ShapeFileWriter.CreateWriter(...)` → 立即 `Close()`，**只创建空 shapefile 骨架**（.shp/.shx/.dbf）；要素由 Esri `ShapefileFeatureTable.AddFeaturesAsync` 写入，`.prj`/`.cpg` 由 MapBoard 手写，Multipoint 靠直接改 `.shp` 第 32 字节为 8。用到的 EGIS 类型仅 `ShapeFileWriter`/`DbfWriter`（间接）/`DbfFieldDesc`/`DbfFieldType`/`ShapeType`。
- `MapBoard.UI/UI/MainWindow.xaml.cs` 只有 `using EGIS.ShapeFileLib`（死引用，B3 已删）；`MobileGeodatabase.cs` 在 B2 时已无 EGIS 引用（此处早先的记录已过期，B3 实测全仓仅 2 处 `using EGIS`）；`Package.cs`/`MgdbMapLayerInfo.cs` 里的 `ShapefileFeatureTable` 是 **Esri** 类型。
- `EGIS.Projections` 全仓零引用（硬编码 `proj_6_1.dll` 且仓库无该 DLL）→ 整体删除。
- `EGIS.ShapeFileLib` 共 21 个文件、约 2.4 万行（总行口径），其中 `ShapeFile.cs`（约 1.4 万行，含读取与渲染）等读与渲染代码 MapBoard 不用；writer 的 `AddRecord` 记录写入路径也不用（Esri 负责）。真正需要的只是 `CreateWriter`/`Close` 的头文件写法 + `DbfWriter`（约 250 行）+ 类型定义，约 300~400 行。
- `EGIS.ShapeFileLib` 的 13 个源文件带 **LGPL-3.0** 头；仓库根当前没有 LICENSE 文件。

**做法（D5 已定 A）**：按 shapefile 公开格式**自写骨架 writer**——内置 4 种几何类型（Point/PolyLine/Polygon/Multipoint）的空 `.shp/.shx` 模板 + 按字段表生成 `.dbf` 头，约 300~400 行，用旧产物 golden 对照；**不搬 EGIS 源码**，不涉及 LGPL。被否决：B 搬源码（需保留版权头、附 LGPL 全文、README/安装包声明，静态链接合规由项目承担）；Esri 原生建库（200.8.3 的 `ShapefileFeatureTable` 只有 `OpenAsync`/`Close`，无 `Create`）；NetTopologySuite.IO.ShapeFile（可建库但引入新依赖）。

无论哪种，都删除 `EGIS.ShapeFileLib`/`EGIS.Projections` 工程、`geomutil_lib*.dll`、sln 条目与两个 csproj 的项目引用；验收见 B3。

**B3 执行结果（2026-12-01）**：
- 新增 `MapBoard.Core/IO/Formats/ShapefileSkeletonWriter.cs`（约 240 行，纯托管、同步写 5 个文件），替换 `CreateEgisShapefileAsync`；要素仍由 Esri 写，导出编排留在 `Shapefile.cs`。
- 顺带删掉 4 个无调用者成员（`CloneFeatureToNewShpAsync`/`CreateShapefileAsync`/`GetExistShapefiles`/`ShapefileExtensions`）与只服务 EGIS 映射的 `GetDefaultLength`；修 D42（`UpdateExtentAsync` 补 await；空图层返回 null 或空 Envelope 时跳过回填）；`WriteDoubleBE` 改名为名副其实的 `WriteDoubleLE`。
- **golden 等价性**：删 EGIS 前用旧实现采集 6 组骨架（点/线/面/多点、5 种字段类型、8 字段表、10 字符字段名），新 writer 逐字节一致；唯一有意偏离是多点 `.shp/.shx` 类型字节都写 8（旧实现只改 `.shp`），记 D60。
- 删除 31 个跟踪文件；sln 删 68 行；`verify.ps1` 8 个工程通过、0 跳过，警告基线 UI 10→2、MAUI 170→148。
- 详细记录与验证证据见 [B3 计划](2026-12-B3-plan.md)。

### 3.3 工程结构（全部 .NET 10）

```
MapBoard.Model        net10.0            DTO + INPC（去 Fody，改 CT.Mvvm ObservableObject）
MapBoard.Core         net10.0            IO / 图层 / 瓦片缓存 / 工程包 / 内化的 Shapefile 写入
MapBoard.Presentation net10.0            服务接口 + ViewModelBase + 共享 ViewModel（无 WPF/MAUI 类型；引用 Model+Core，B6 落地）
MapBoard.UI           net10.0-windows    WPF 视图 + 平台服务实现 + MapBoard.Wpf 引用
MapBoard.Wpf          net10.0-windows    内化的 FzLib WPF 层（命名空间 MapBoard.Wpf.*，基于 iNKORE.UI.WPF.Modern）
MapBoard.MAUI         net10.0-android  安卓视图 + 平台服务实现 + Presentation 引用
MapBoard.Extension*   net10.0            扩展接口与实现
（EGIS.* 已删除）
```

- **ArcGIS 约束**：ArcGIS 类型可留在 `MapBoard.Core`/`MapBoard.UI`/`MapBoard.MAUI`（现状 Core 有 59 个文件在 `Mapping/` 外使用 Esri，不强求移出）；`MapBoard.Presentation` 禁止直接使用 ArcGIS，只引用 `MapBoard.Model`（需要 Core 抽象时在 B6 细化计划单列）。
- 桌面与安卓各自实现 `IDialogService`/`INotificationService`/`ILoadingService`/`INavigator`/`IFileDialogService`/`IMapInteractionService`。

### 3.4 MVVM 边界（“完全”的定义）

ViewModel 持有状态、命令、校验与编排；保留 code-behind 的五类：地图控件内部、自绘控件（ColorPicker 等；GPX 图表已在 B2 删除）、拖拽适配、11 个 CommonDialog 薄壳、窗口生命周期。Core/Model 的 INPC 迁移到 CommunityToolkit 的 `ObservableObject`（或等价 `[DoNotNotify]` 处理），保证“全仓 0 Fody”。

### 3.5 性能

不设优化目标；只做：修台账里的生命周期泄漏（L1~L8）、修正确性缺陷时顺带消除明显浪费、B1 记录三项基线并在终版复测（±10% 抖动）。

### 3.6 工程性机制（复核新增）

- **数据隔离**：手测只在**完整程序目录副本**上进行——把构建输出（exe + 依赖 + `res`）整体复制到仓库外目录，副本里放 `CONFIG_HERE`，从副本启动。原因：`App.xaml.cs:101` 启动时无条件 `Directory.SetCurrentDirectory(ProgramDirectoryPath)`，便携路径相对 **exe 目录**解析，`-WorkingDirectory` 无效；副本缺 `CONFIG_HERE` 会走 `%LocalAppData%` 写真实数据。因此：① 无 `CONFIG_HERE` 的副本禁止手测；② 启动后校验 `Directory.GetCurrentDirectory()` 等于副本目录；③ `scripts/restore-testdata.ps1` 只还原副本内 `config.json`/`Data`/`Backup`。
- **工作区**：主工作区 `C:\Users\autod\Documents\GitHub\MapBoard` 已在 `refactor/v2` 上（2026-12-01 建立并提交文档）；如需对照旧基线，用临时 worktree 检查，不在里面构建。
- **提交点**：每批独立 commit（按你的决定，不打 tag、不做 git bundle），提交标题以 `B<N>: ` 开头便于定位与 revert；回退用 `git revert` 或从上一提交切出新分支。
- **校验脚本**：`scripts/verify.ps1` 是验收/闸门判定的唯一入口：**自动发现仓库内所有可构建的 `.csproj`**（不存在的直接跳过并在报告列出，不手工维护阶段清单），逐个构建、警告数对比、`git status` 干净检查。开发中允许单工程 `dotnet build <proj>` 增量编译；不直接构建 `地图画板.sln`（历史上含 wapproj 缺 19041 平台工具，该工程已于 B12 删除）。全量单测只在阶段四执行。
- **底账维护**：`docs/refactor/2026-12-baseline-inventory.md` 是缺陷/白名单/删除面/泄漏链/手测清单的唯一来源；每批关掉的条目在台账里改状态。
- **UI 自动化**：`MapBoard.UiTests`（FlaUI + UIA3 5.0.0，不引用 `MapBoard.UI`，纯黑盒驱动便携副本）+ `scripts/verify-ui.ps1` 独立入口；`scripts/verify.ps1 -IncludeUi` 追加运行。只覆盖**窗口层**：主窗口出现、启动期提示框文案、数据隔离提示、关闭时长、单实例；地图渲染内容（ArcGIS 原生渲染）与鼠标拖拽绘制不在 UIA 可见范围，仍归手测。需要已登录且未锁屏的交互式桌面会话，无 CI 环境下只能本机跑；提示框是 ModernWpf ContentDialog，渲染在**主窗口内部**（不是独立顶层窗口），且启动期必须在 `ContentRendered` 之后弹（见 D53）。

---

## 4. 批次路线图

每批 = 一次完整 vibe-coding 五阶段流程，独立 commit；批次间不自动连跑。

| 批次 | 名称 | 目标与边界（方向） | 退出标准（可判定） | 依赖 | 粗估 |
|---|---|---|---|---|---|
| **B0** | 数据安全闸门 | 确认工作区在 `refactor/v2`（2026-12-01 已建立，主工作区即开发区）；建 `MapBoard.Tests` 骨架与样本夹具（副本 + `CONFIG_HERE` + `restore-testdata.ps1` + 构造旧 Shapefile/坏包/空几何样本）；修 P0 数据类缺陷 D01~D06、D23、D24、D37；建 `verify.ps1` 与 `measure-baseline.ps1`；缺陷台账/计划/AGENTS.md 入库；手测改到副本上 | 每条有回归测试或可复现手测步骤；坏包不再损坏现有工程；`verify.ps1` 可跑 | dev 可构建 | 3~4 天 |
| **B1** | 环境与测试地基 | 根 `global.json` 锁 SDK `10.0.400`；安装 .NET 10 MAUI workload + Android SDK/JDK（`dotnet workload install` 后断言 `dotnet --version` 为 `10.0.4xx`）；在 refactor worktree 验证 dev 的 MAUI 可构建；Esri 升级到 200.8.3；补 Core/Model 特征测试；记录绑定错误全量基数与三项性能基线；升级可安全升级的漏洞依赖；适配构建脚本 | `verify.ps1` 通过；桌面可启动；桌面冒烟五步通过（加载旧工程→地图交互→编辑→保存→重开），Esri 200.8.3 冒烟失败则项目级回退 200.8.0 并报告；MAUI 可构建（环境装不上时：记录原因 → B1 带条件通过，B2/B4 的安卓手测项记“待验”、不阻塞桌面批次） | B0 | 2~4 天 |
| **B2** | 功能裁剪 | 删三维全部、删瓦片下载拼接器、GPX 工具箱二维化并精简（逐项对照底账 C 节保留清单）；清死配置/资源/可去包（EmbedIO 等）；**取消 `tile` 启动参数**（2026-12-01 追加：删分支后带该参数启动等同无参）；修 D07、D19、D26、D30、D31、D44、D50；**追加**：死代码/死配置清理、带样式 GeoJSON 与安卓 GeoShare/码表裁剪、ImageSharp→平台钩子、Histories 上限与撤销修复、批量删除性能（D33/D57）、D55/D56/D46；详见 [B2 计划](2026-12-B2-plan.md) | `verify.ps1` 通过；三维/下载器无入口；C 节保留清单逐项通过；MAUI 构建 + 轨迹页手测通过（安卓环境未就绪时记“待验”）；旧 `config.json` 打开不报错、`BaseLayers` 底图源不丢（下载器专用的 `Tile_Urls` 按 2026-12-01 裁决不再保留） | B1 | 4~6 天（实际 11~13 天，见 B2 计划） |
| **B3** | EGIS 内化 | 按 **D5=A** 实现：内置 4 种几何类型的空 `.shp/.shx` 模板 + 按字段表生成 `.dbf` 头（规划估 300~400 行、实际约 240 行，不搬 LGPL 源码）；**在删 EGIS 工程前**用旧实现生成**合成 fixture 的 golden 产物**（Q4 裁决：以 base64 常量落在测试源码里，仓库不放二进制样本，便于删除后复跑）；机械项：删除两个 csproj 的 EGIS `ProjectReference`、删 `MainWindow.xaml.cs` 的 EGIS 死 `using`；删除 `EGIS.ShapeFileLib`/`EGIS.Projections` 工程、`geomutil_lib*.dll`、sln 条目；**执行时追加**：删 4 个死成员、修 D42、记 D60、golden 以 base64 常量入库、加 Esri round-trip 单测；详见 [B3 计划](2026-12-B3-plan.md) | EGIS 工程与原生 DLL 全部消失；纯托管单测：新 writer 产出的空骨架与 golden 逐字节/逐字段比对通过（不依赖 ArcGIS；**dbf 头第 1–3 字节沿用旧值 `0x95/0x01/0x01`，即 `DateTime.MinValue`，不写当天日期**）；应用内导出后用 GIS 工具可打开、再导回 round-trip 一致；Multipoint 的 `.shp`/`.shx` 第 32 字节、`.prj`/`.cpg`、非 ASCII 字段名截断为 10 字符三项专项验证；`verify.ps1` 通过 | B2 | 3~4 天（实际 1 天，见 B3 计划） |
| **B4** | FzLib 核心迁移 | **已完成（2026-12-01）**：引 NuGet `FzLib` 3.3.6（中央包管理）；迁移 6 类调用共 88 处（`Program.App` 14、序列化 5、`GetNoDuplicateFile` 1、`AddOrSetValue` 1、`Notify`/`SetValueAndNotify`/`TimeoutAfter`/`ForEach` 67，其中 1 处是 `List<T>.ForEach`）；3 个最小本地实现替代 v3 已删能力，**不建兼容层**；清 54 条死 using；**`libs/FzStandardLib.dll` 的物理删除移到 B5**（它是 `FzCoreLib.Windows`/`ModernWpf.FzExtension` 的程序集级运行时依赖，`SingleInstance` 内部用到 `SimplePipe`）；另删 MAUI 的 `AutoMapper` 死依赖；导出设置 `.mbconfig` 改为缩进（唯一行为变更） | `verify.ps1` 通过（8 工程、0 跳过、警告 delta 0）；四个工程 0 错误；`MapBoard.dll`/`Core.dll`/`Model.dll` 引用表无 `FzStandardLib`；旧 API 残留 0；**新增 14 条单测通过**（全量 189→203 留阶段四）；**手测未执行**（`checklists/B4.md` 标 ⏳，桌面与安卓真机均留阶段四） | B3 | 3~5 天（**实际 1 天**） |
| **B5** | FzLib 界面层内化 + UI 库换 iNKORE | **已完成（2026-12-01）**：建 `MapBoard.Wpf`（net10.0-windows10.0.19041、UseWPF、程序集名 `MapBoard.Wpf`），从 `master@224cc5b` 源码搬入**实际被引用**的约 3,100 行（51 个 .cs/.xaml 共 3,331 行，含 csproj 与 README 为 53 个文件 3,402 行）；**同一批**把桌面 UI 库换成 `iNKORE.UI.WPF.Modern 0.10.2.1`（32 个 XAML 的 `ui:` xmlns、33 个 .cs 的 `using ModernWpf*`）；`SingleInstance` 自写为命名互斥量（不搬 `SimplePipe`，切断 `FzStandardLib` 运行时依赖）；修 **D10** 与 **D62**；`libs/` 5 个 DLL + 目录 + sln 里的 `libs` 解决方案文件夹全部删除；`MapBoard.Tests` 改 `net10.0-windows` + `UseWPF` 并引 `MapBoard.Wpf`，新增 51 条单测；详见 [B5 计划](2026-12-B5-plan.md) 与 [B5 清单](checklists/B5.md) | `libs/` 已删除且重编后输出目录不再出现 4 个旧程序集（`FzCoreLib.Windows`/`ModernWpf.FzExtension`/`FzStandardLib`/`ModernWpf`）；`ModernWpfUI` 包引用消失、`iNKORE` 三个程序集进输出；`verify.ps1` 9 工程通过、警告 delta 全 0；`verify-smoke.ps1` 五步 + `verify-ui.ps1` 10/10（覆盖启动期弹框时序）；51 条新单测通过（全量 254 通过）；**目视验证**：对话框家族 14 张截图 + 真实程序里设置面板与“新建图层”3 张（iNKORE 渲染正常）；其余手测项（蛇条四种、连发串行、滚动、缩放、拖拽、主题、紧凑模式、文件关联、Release 异常捕获）仍标 ⏳ | B4 | 8~10 天（**实际 1 天**） |
| **B6** | MVVM 基础设施 + 共享层 + 样板 | **已完成（2026-12-02）**：新建 `MapBoard.Presentation`（net10.0，引用 Model+Core，不引 WPF/MAUI）= `ViewModelBase` + 5 个非地图服务接口（IDialogService/ISettingsService/INotificationService/ILoadingService/IFileDialogService，**`INavigator` 推迟到 B9**）+ 8 个样板对话框 VM；桌面端 5 个服务实现 + DI 接线；**Core/Model 去 Fody**（11 类 84 属性 + 10 类 32 属性改 `ObservableObject`/`SetProperty`，UI 的织入面留 B9）；绑定量接入；修 12 条缺陷（D09/D11/D12/D17/D18/D20/D38/D40/D41/D45/D48/D54）+ D17 的可见占位另记 **D63（B9）**；`ValueTypeWrapper`/`FieldAssignmentType` 从 UI 移入 Model 以便共享；详见 [B6 计划](2026-12-B6-plan.md) 与 [B6 清单](checklists/B6.md) | 样板对话框功能等价；本批改动视图绑定错误计数 = 0；Core/Model `FodyWeavers.xml` 删除；VM 单测全绿 | B5 | 5~7 天（实际 1 天） |
| **B7** | 地图交互门面化 | `IMapInteractionService` 一次成型（绘制/选择/吸附/定位/POI 叠加）；清 static `Instances`、事件退订、定时器取消；修 D08、D14、D15、D27、D28、D32~D35；本批建立 12 条快捷键回归清单 | 快捷键清单通过；开关窗口 10 次内存/线程无线性增长；地图层无 static 实例 | B6 | 5~7 天 |
| **B8** | MVVM 迁移：对话框与工具 | AddLayer 家族 4 个、属性表、定义查询、历史、选择、图片、QueryFeaturesDialog、扩展面板、Bars、设置页、GPX 工具箱外壳；修 D13、D39、D46、D49 | 底账 B 节这批（20 个）全部有 VM；模态返回值/快捷键/拖拽语义手测通过；单测补齐 | B7 | 8~12 天 |
| **B9** | MVVM 迁移：面板与主窗口 | **已完成（2026-12-02）**：最后 6 个视图迁 VM（设置页、底图面板、图层列表、图层设置、侧栏、主窗口）；`SplashWindow`/`App` 按「窗口/Application 生命周期」判定不迁（白名单 34→32）。**`Config` 搬 `MapBoard.Presentation`** 并实现 `ISettingsService`，XAML 里 24 处 `x:Static Config.Instance` 清零；**全仓 Fody 清零**（删 `FodyWeavers.xml`、3 个遗留 `.xsd`、两处包引用；`UserControlBase`/`WindowBase` 去掉 INPC 与构造期 `DataContext = this`）。新增 `INavigator`/`IMapFileService`/`IBaseLayerService`/`ITileCacheService`。修 D25（20 Hz 常驻循环 → 按需定时器 + `MapScaleCalculator`）、D29、D36、D47、D63、D74 与 L2/L8，新登记并修 D75/D76。开发委托 7 个子代理（B~H 包）。详见 [B9 计划](2026-12-B9-plan.md) 与 [B9 清单](checklists/B9.md) | 全仓 `FodyWeavers.xml` = 0 且产物无 `PropertyChanged.dll`；XAML 无 `Config.Instance` 静态绑定；单测 508 条全绿；**手测与 `verify*` 脚本留阶段四**（本批未跑） | B8 | 6~9 天（实际 1 天） |
| **B10** | 安卓：共享层与修复 | **开发完成（2026-12-02，待复核/验证）**：依赖升 `CommunityToolkit.Maui 16.0.0` + `Microsoft.Maui.Controls 10.0.110`；MAUI `Config` 改名 `MobileConfig` 并接入 `MapBoard.Presentation`；`PopupMenu` 按 v2 API 重写（`Margin` + `H/V=Start` 锚定、翻转/钳制、去 ListView/TextCell/视觉树反查、抽 `IPopupMenuService`）；绑定失败改走 `BindingDiagnostics.BindingFailed`（**TraceListener 抓不到**、开关默认关，验证构建加 `-p:EnableDiagnostics=true`），新增 `scripts/collect-bindings-android.ps1`；修 D22、D51。**D21 已随 B2 删除 GeoShare 销号，无需处理**。详见 [B10 计划](2026-12-B10-plan.md) 与 [B10 清单](checklists/B10.md) | APK 可构建可安装（已装真机）；启动/菜单/深色/绑定计数已验（`ours=0`），轨迹与列表行菜单 ⏳；D51 有台账条目与验证步骤；绑定诊断计数 = 0 | B6、B9 | 4~6 天（实际 <1 天） |
| **B10.1** | 安卓：原生界面外壳与稳定性 | **开发完成（2026-12-02，待复核/验证）**：菜单换 `Android.Widget.PopupMenu`（带标题的走 Material 列表对话框），loading 换原生不可取消进度框，设置/查询/样式/属性表四个弹窗换原生对话框（新增 `NativeDialogHost`，`PopupOptions.Shape` 白框根因消失，D79 关闭）；6 个 `ListView` + 1 个 `TableView` 全部换 `CollectionView`，图层面板改成 `IsGrouped` 原生分组；GPX 列表每次打开都刷新 + 刷新入口（D81）；侧栏四个布局缺陷与空状态；主题阴影、强调色、按钮/链接样式统一；5 条必修崩溃（`Distance` 404 条、`ClearSelection`、包围盒、GPX 文件不存在、`TrackService` ctor）+ 退出方式（`FinishAndRemoveTask` + 结束进程）+ 崩溃日志 60 秒节流；edge-to-edge 做到窗口层（D78 部分达成，页面内容仍被 MAUI inset）。详见 [B10.1 计划](2026-12-B10.1-plan.md) 与 [B10.1 清单](checklists/B10.1.md) | MAUI Debug 0 错误；共享层与测试工程 0 警告 0 错误；新增 19 条单测（分组 11 + 节流 8）与既有分类器 21 条全绿；真机验收：原生菜单/设置对话框/图层面板/地图包面板/轨迹面板截图、无白色光晕、强调色为绿；`ListView`/`TableView`/旧弹窗外壳 grep 为 0 | B10 | 1~2 天（实际 <1 天） |
| **B10.2** | 安卓：状态栏与 edge-to-edge 收尾 | **已完成（2026-12-03，复核与验证通过并已提交）**：探针一次判定根因——色带不是系统栏画的，而是 `MapPage.xaml` 里包裹 `MainMapView` 的 Grid 漏写 `SafeAreaEdges="None"`，MAUI 10 按默认 `Container` 补了状态栏高度的顶部内边距、把地图顶下去 136px，页面背景在栏区露出。修复为该 Grid 显式 `SafeAreaEdges="None"`（真 edge-to-edge，未降级成自绘色块、未改 targetSdk/依赖）。新增 `scripts/verify-android-uibar.ps1` 像素断言（平移前后对比状态栏区域，正向 97.8% / 负向对照 0.0% 均符合预期）与 `MauiSafeAreaTests`（11 条 XAML 结构守卫）；模拟器实测深/浅主题、竖/横屏、左侧 136px 挖孔、底栏逐像素无回归；阶段二复查又修掉侧栏顶部双倍留白（D84，实测 304px→168px）。详见 [B10.2 计划](2026-12-B10.2-plan.md) §13 | 模拟器（API 36）上状态栏区域为地图表面、横竖屏与浅深主题均通过；真机目视 ⏳（Q9=A 延后）。`verify-android-uibar.ps1` exit 0 | B10.1 | 0.5~1 天 |
| **B11** | 安卓：MVVM 迁移 | **已完成（2026-12-03，已提交 `ed55468`）**：8 个 MAUI 手写 INPC ViewModel 全部迁入 `MapBoard.Presentation/ViewModels/Mobile/`，并新增主页面/标签页/对话框共 12 个 VM（`MainPageViewModel`、`TrackViewModel`、`SettingViewModel` 等）；**9 类静态入口清零**（`MainPage.Current` 35、`MainMapView.Current` 73、`MainMapView.instances/currentStatus`、`MobileConfig.Instance` 34、`TrackService.Current` 16、`MenuService.Instance` 8、`NativeBusyIndicator.Instance` 3、`SafeArea` 静态类、`App.Services`、`ProgressPopup` 静态门面），改为 `MauiProgram` 全量 DI + 构造注入；新增共享契约 `IMobileSettingsService`/`ITrackService`（含 `TrackLocationSnapshot`）/`ISafeAreaService`/`IMobileShell`/`IMobileStoragePaths`/`IMobileMapService`，扩 `IDialogService.ShowActionSheetAsync`、`INavigator.ExitAsync`；`DisplayAlert` 28 + `DisplayActionSheet` 3 归零；并入 D83（属性表横向滚动）、D85（挖孔读入 + 四边显式安全区）、`Keyboard="Numeric"` 核对（设置页原有）、屏幕圆角余量；删死代码 `ViewBox.cs`/`ProgressPopup`/旧 VM 与模型、5 个 GBK 文件转 UTF-8。详见 [B11 计划](2026-12-B11-plan.md) §12 与 [B11 清单](checklists/B11.md) | 见 [checklists/B11.md](checklists/B11.md)：构建 0 错误、守卫测试（源码文本断言）全绿、模拟器端到端待阶段四；真机项 ⏳ | B10.2 | 8~12 天 |
| **B11.1** | 桌面：静态状态清理（**已完成 2026-12-03，已提交 `56d3c88`**） | B11 只清安卓侧；桌面仍有静态服务定位与全局状态：`AppServices` 63 处（`IServiceProvider` 静态门面）、`Config.Instance` 54 处（`MapBoard.Presentation/Config.cs` 仍在）、`FolderPaths` 52 处（Core 静态类，跨 5 个工程）。本批把这三类改成构造注入/生命周期管理，消灭桌面端的静态访问点（DI 注册的 singleton 实例保留） | 桌面代码无 `AppServices`/`Config.Instance`/`FolderPaths` 静态访问点；全量单测与 UI 冒烟通过 | B11 | 2~4 天 |
| **B12** | 发布收尾 | **验证通过（2026-12-03），待提交**：版本号统一为 `2026.12.5`（四处来源 + 根 `Directory.Build.props` 单源，单测守护）；`installer.nsi` 重写（UTF-8/BOM、安装源改 `WPF_Contained`、`RequestExecutionLevel admin`、完成页 `.exe`、VC++ 运行库检测、lzma）并由 `build.ps1` 产出安装包（解包校验与解包产物启动冒烟通过；**安装/卸载实机测试用户裁决跳过，2026-12-03**）；**移除 MSIX**（删 `MapBoard.Package` 工程、54 个文件、清 sln 条目）；删除过期 `操作说明文档.docx`；README 重写 + `docs/refactor/2026-12-dependency-audit.md` 依赖漏洞审计。**用户裁决不做**：不合并 dev/master、不打发布 tag、keystore 与明文口令维持现状（遗留项）、不建 CHANGELOG；`copyRuntimes.ps1` 早已在 B1 删除（总规划该条过时） | 版本号一致（单测守护）；安装包可构建且解包校验通过（安装/卸载实机测试用户裁决跳过）；MSIX 与过期手册已移除；`dotnet list package --vulnerable` 已登记；合并/tag/签名材料按用户裁决不做并留痕 | B11 | 3~5 天 |

**总计约 59~90 个工作日**（含 B11.1 的 2~4 天，不含审查等待）。单批超估算 50% 即停、拆批或重估。

---

## 5. 每个批次怎么走

1. 阶段一 计划：产出该批细化计划 → 闸门1。
2. 阶段二 开发：一次性完成 + 同步写单测；自动续行到闸门2。
3. 阶段三 复核：独立子代理交叉复核，循环到收敛 → 闸门3。
4. 阶段四 验证：你选 A 全量单测 / C 发布测试（可多选）；默认建议 A+C，手测清单作为 C 的组成部分。B 只适用于 GeoShare/扩展接口这类可调接口，主程序流程以 C（含手测）为准 → 闸门4。
5. 阶段五 提交：独立 commit（不打 tag、不 bundle），提交信息中文并注明跳过项 → 闸门5 授权。

长批次（B5、B6、B7、B8、B9、B11，估算 ≥5 天）在阶段二设两个检查点：完成计划项 1/3、2/3 时各播报一次“完成项/在飞项/偏差”；到检查点未达预期即停下报告，不闷头做完。检查点由我主动触发。

---

## 6. 横切规则

- **数据**：格式与文件结构不变；手测只在副本上跑；三类样本见底账 E 节。
- **测试**：`MapBoard.Tests`（xUnit，net10.0，单线程）；B0 建骨架，B1 补 Core/Model 特征测试，之后每批随代码补；报告附覆盖率（不设硬门槛）。VM 默认放 `MapBoard.Presentation`（可直接测）；确需 WPF 绑定的 VM 留在 `MapBoard.UI` 时，加 `MapBoard.UI.Tests`（net10.0-windows）承载其单测——B6 计划阶段先定归属。
- **构建**：`scripts/verify.ps1` 是验收/闸门判定的唯一入口（构建解决方案内可构建工程；警告数对比；`git status` 干净）；开发中允许单工程 `dotnet build <proj>`；不直接构建 `地图画板.sln`（历史上含 wapproj 需 19041 平台工具，该工程已于 B12 删除）。全量单测只在阶段四执行，阶段二只跑相关测试文件。
- **SDK**：根 `global.json` 锁 `10.0.400`，全仓单一 SDK；MAUI workload 与 Android SDK/JDK 在 B1 安装并断言版本。
- **代码**：C# 14（net10 默认）；注意 `field` 关键字（CS9273 的触发源）；中文注释与文档，中文引号用 “”；不动 `ReleaseWithoutGDAL` 配置名。
- **命名**：内化的 FzLib 源码用 `MapBoard.Wpf.*`；内化的 EGIS 写入代码落在 `MapBoard.IO.Formats.ShapefileSkeletonWriter`（B3 实际采用；未另开 `Shapefile.*` 子命名空间，因为只有一个类型）。
- **分支与提交**：`refactor/v2` 推进；每批独立 commit；push 单独授权。
- **台账**：缺陷/删除面/白名单/泄漏链只在底账文件维护状态。
- **敏感信息**：`%LocalAppData%` 副本与 `config.json` 里的 token 不进仓库；keystore 与明文口令在 B12 处理。

---

## 7. 风险与应对

| # | 风险 | 应对 |
|---|---|---|
| R1 | EGIS 写入链路抽取时混入 `System.Drawing`/原生依赖，或产出的空骨架不能被 Esri 正常打开 | **已验证消除（B3）**：新 writer 不引用 `System.Drawing`、不含 unsafe/P-Invoke；6 组 golden 逐字节一致；Esri round-trip 单测（装载→写要素→重开读回）通过 |
| R2 | 内化 WPF 层后 ContentDialog 生命周期细微变化 | B5 手测 11 个对话框 + 蛇条 + 主题；差异在闸门2 报告 |
| R3 | 47 处 XAML 程序集引用替换遗漏 | 全仓搜索 + 编译 + 逐个对话框手测 |
| R4 | MVVM 迁移中 WPF 绑定静默失败 | 每批用绑定错误计数判定；视图逐个手测 |
| R5 | 数据迁移链脆弱 | B0 先修数据安全；B6 补迁移/坏包测试；不改格式 |
| R6 | 安卓端环境（MAUI workload/Android SDK/JDK）装不上 | B1 按目录/版本断言安装；装不上则记录原因、带条件通过、后批补验或你裁决 |
| R7 | 测试数据污染真实数据 | 完整程序目录副本 + `CONFIG_HERE` + 启动校验 CWD + 还原脚本；真实目录不写入 |
| R8 | 方向错误或超支 | 估算×1.5 即停并让你裁决；每批闸门前报告进度与偏差 |
| R9 | 外部依赖漏洞（ImageSharp 3.1.12、SQLitePCLRaw 2.1.11 等） | B1 跑 `dotnet list package --vulnerable`，能升的升、不能升的登记理由 |
| R10 | 发布收尾受阻（MSIX 需 19041 SDK、keystore 历史） | **已处置（B12）**：用户裁决不再走 MSIX，`MapBoard.Package` 工程与图标已删除；keystore/明文口令问题登记为遗留项，本批不动、不重写历史 |
| R11 | EGIS 骨架写出后 Esri 打不开/行为不符（尤其 Multipoint 的 `.shp` 第 32 字节补丁、`.prj`/`.cpg`、非 ASCII 字段名截断） | **已消解（B3）**：Multipoint 改为 `.shp/.shx` 类型字节都写 8（旧实现 `.shx` 是 1，D60），Esri 侧 round-trip 单测通过；`.prj`/`.cpg` 字节与旧实现一致；非 ASCII 字段名复刻旧行为（ASCII 落为 `?`）并有单测。QGIS/GDAL 端到端在 B3 阶段四执行 |
| R12 | LGPL-3.0 合规 | **已消除**：D5=A，自写骨架 writer，不搬 EGIS 源码；若将来改选搬源码才需保留版权头与 LGPL 全文 |
| R13 | 本地单副本、无远端备份（不打 bundle、不 push） | 每批 commit 标题以 `B<N>: ` 开头便于定位与 revert；合并前不删 `refactor/v2`；B12 用户裁决**暂不合并、不推 master**，缓解顺延到真正发布时 |
| R14 | Esri 200.8.0→200.8.3 补丁升级引入行为差异 | B1 冒烟五步验证；失败则项目级锁定回 200.8.0 并报告 |
| R15 | 换 iNKORE 后控件模板/主题色/标题栏与 ModernWpf 0.9 有视觉与行为差异（Fluent 2），或重写后的 CommonDialog 与原 DLL 行为不等价（尤其 D53 的启动期弹框时序、静态 `CurrentDialog` 串行队列） | B5 手测 11 个对话框 + 蛇条 + 平滑滚动 + 主题，D53 三处调用点全复测；差异逐条记录，必要时用 `ThemeResources` 覆盖样式；若 iNKORE 侧卡住，退回“先提交内化”，换库另开 B5.5 |
| R16 | `libs/FzStandardLib.dll` 不能随 B4 删除（`FzCoreLib.Windows` 的 `SingleInstance` 内部用其 `SimplePipe`），若误删会在运行期 `FileNotFoundException` 炸单实例/对话框 | B4 只摘代码层直接引用、保留 DLL 并在 csproj 注释说明；B5 内化 `FzCoreLib.Windows`/`ModernWpf.FzExtension` 后再一次性删 5 个 DLL；桌面输出目录三件套（`FzLib`/`FzCoreLib.Windows`/`FzStandardLib`）进 checklist |

---

## 8. 决策状态

**已完成确认（2026-12-01）**：

- 基线 dev、分支 `refactor/v2`、计划文件 `docs/refactor/`。
- **全部工程 .NET 10**，不做 .NET 11、不做双 SDK。
- FzLib 核心锁 3.3.6；界面层源码内化到 `MapBoard.Wpf`、命名空间 `MapBoard.*`。
- **EGIS 取有用源码内化**（Shapefile 写入链路），删除 EGIS 两工程与原生 DLL。
- 新增 `MapBoard.Presentation` 与 `MapBoard.Wpf` 两个工程。
- 数据格式不改；MVVM 五类 code-behind 边界；本轮不做性能优化。
- 安卓与桌面同要求；xUnit + 单线程 + 补全单测。
- **每批独立 commit，不打每批 tag、不做 bundle**；发布 tag（`v*`）在 B12 打。

**D5 已裁决（2026-12-01，你选 A）**：EGIS 内化采用“自写骨架 writer（4 种几何类型空模板 + 按字段表生成 dbf 头）”，不搬 LGPL 源码；B 与 Esri 原生建库两条备选均否决，理由见 §3.2。

**2026-12-01 追加决策**：桌面 UI 库由 `ModernWpf 0.9.6` 换为 `iNKORE.UI.WPF.Modern 0.10.2.1`（WPF 框架与安卓 MAUI 不变）；与 FzLib 界面层内化合并到 B5 一次完成，理由、迁移面与参照实现见 §3.1，风险见 R15。

本计划已通过三方独立复核（合理性/可行性/工程严谨性）并逐条回执收敛；D1~D5 全部裁决完毕，无未决问题。

---

## 附录 A：与「11 项计划要素」的对应

| # | 要素 | 本文件位置 | 细化时机 |
|---|---|---|---|
| 1 | 功能需求 | §1 | 批次计划逐条展开 |
| 2 | 技术方案（含否决项） | §2、§3 | 批次计划补充 |
| 3 | 系统结构 | §3.3 工程结构 | 批次计划细化 |
| 4 | 数据结构 | §2“格式不改”；底账 E 节样本 | B0/B6 计划 |
| 5 | 模块划分 | §3.3、§3.4 | 批次计划写职责边界 |
| 6 | 交互逻辑 | §3.4 + B2 删留清单 | 相关批次计划 |
| 7 | 异常情况 | 底账 A 节 D01~D50（D43 与 D15 重复；D51 为待补 Popup 项） | B0/B6/B10 计划 |
| 8 | 边界条件 | 底账 E 节（坏包/空几何/非 ASCII） | B0 计划 |
| 9 | 修改范围 | §4 + 底账 B/C/G 节 | 批次计划给文件清单 |
| 10 | 实现步骤 | §4、§5 | 批次计划给有序步骤 |
| 11 | 测试方案 | §6 + 底账 A 节 | 批次计划给测试落点 |

## 附录 B：单元测试补全清单

| 范围 | 要测的模块 |
|---|---|
| Core 转换 | 坐标转换（WGS84/GCJ02/CGCS2000）、GPX 解析与序列化、CSV/CSVXY/GeoJSON/KML/Shapefile 导入导出 round-trip |
| Core 迁移 | `PackageMigration`、`VersionTransition`、旧包/旧工程 → 新结构、坏包/坏 JSON 兜底 |
| Core 逻辑 | `QuerySqlBuilder`、样式与符号转换、字段类型兼容、瓦片缓存键与范围计算、图层顺序与集合操作 |
| EGIS 内化 | 骨架 writer 与旧产物 golden 对照（字节/字段/字节序）；Multipoint 第 32 字节、`.prj`/`.cpg`、非 ASCII 字段名截断 |
| ViewModel | 每个迁移后的 VM：命令 CanExecute、输入校验、状态流转、错误提示路径 |
| 不做 | 依赖 ArcGIS 运行时、真实窗口/GUI、真实网络的部分（手测清单覆盖） |




