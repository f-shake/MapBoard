# MapBoard 重构底账（2026-12 盘点）

> 用途：让计划里的“修问题 / 删功能 / MVVM 覆盖 / 泄漏清理”有可勾销的清单，不再是数字摘要。
> 来源：2026-12-01 对 `origin/dev @ 6359ac6` 的只读审计（6 个子代理 + 人工复核），每条带文件与行号。
> 状态列口径：`本轮修` / `本轮不修（理由）` / `随批处理（批次号）`。

## A. 缺陷台账（50 条，其中 D43 与 D15 重复，唯一 49 条；B0 新登记 D52；UI 自动化批次新登记 D53；B1 新登记 D54；B2 新登记 D57~D59；B3 新登记 D60、D61）

> **B0 进展（2026-12-01）**：D01~D06、D23、D24、D37 已关闭；自动化覆盖范围：D01（包校验侧）、D02/D03（文件级回滚与隔离）、D04、D23（解析与损坏兜底）、D37；D05/D06/D24/D52 与导入编排层为手测（见 B0 计划 §11、§12）。新发现并登记 D52，同批修复。

> **B2 进展（2026-12-01）**：关闭 D07/D15/D16/D19/D21/D26/D30/D31/D32/D33/D43/D44/D46/D50/D55/D56 与 L7；新增并修复 D57（批量删除慢）、D58（自定义捕捉死代码与承诺变更）。D07/D26/D30/D31/D44/D50/D21 属“随功能删除”。平板手测新增 **D59**（MAUI 弹窗/提示投机写法），按用户裁决本轮不修，排到 B10/B11。
> **B3 进展（2026-12-01）**：D42 提前到本批修复（`UpdateExtentAsync` 补 await），新增并修复 **D60**（多点 `.shp/.shx` 类型字节不一致）；EGIS 内化完成（§G），`EGIS.ShapeFileLib`/`EGIS.Projections` 两工程与 `geomutil_lib*.dll` 已删除。
> **UI 自动化批次（2026-12-01，B0 之后）**：建立 `MapBoard.UiTests`（FlaUI/UIA3）与 `scripts/verify-ui.ps1`；随之发现并修复 **D53**（启动期提示框永久挂起，并把后续提示一起堵死）。自动化覆盖扩展到：D02/D23 的**用户可见提示**、启动/关闭、单实例。原“手测未覆盖”清单只剩 4 项（D01 导入零变更、D04 非空目录导出、D05/D52 两档样式、D06 5000+ 要素简化），见 B0 清单 §记录表。

> **B7 进展（2026-12-02）**：关闭 **6 条**——D08/D14/D27/D28/D34/D35；新登记 **D65**（GPX 视图多选修饰键算而未用，本轮不修）。地图视图的两个 static 实例列表与 `static BoardTask` 全部删除，改为可注入的 `IMapViewRegistry`（弱引用，`Loaded`/`Unloaded` 登记注销）；`MapBoard.UI/EditorHelper`、`SelectionHelper`、`OverlayHelper` 降为程序集内可见，对外统一走 `MapBoard.Presentation` 的 `IMapInteractionService`（桌面实现 `MapInteractionService`）。泄漏链 L1/L2/L3/L6/L8 的处理见 `checklists/B7.md` §C。

> **B6 进展（2026-12-02）**：关闭 **12 条**——D09/D11/D12/D17/D18/D20/D38/D40/D41/D45/D48/D54；D17 只做到“配置不再被保存抹掉”，可见占位另登记 **D63（B9）**。同批把 `MapBoard.Model`/`MapBoard.Core` 的 PropertyChanged.Fody 全部摘除（11 类 84 属性 + 10 类 32 属性），改 CommunityToolkit.Mvvm 的 `ObservableObject`/`SetProperty`。新增 `MapBoard.Presentation`（8 个样板对话框的 ViewModel + 5 个服务接口），`MapBoard.UI` 接入 DI 并落 5 个服务实现。

### P0 数据丢失 / 崩溃（8）

| ID | 问题 | 位置 | 本轮处理 |
|---|---|---|---|
| D01 | 导入地图包先清空数据库再校验包内容，坏包直接抹掉时前全部图层 | `MapBoard.Core/IO/Package.cs:165,171-175` | 已修（B0） |
| D02 | 打开 geodatabase 失败被空 catch 吞掉，`Current` 停在已关闭对象 | `MapBoard.Core/IO/MobileGeodatabase.cs:82-90` | 已修（B0） |
| D03 | 替换地理数据库先关库置 null 再复制，失败无回滚 | `MapBoard.Core/IO/MobileGeodatabase.cs:93-101` | 已修（B0） |
| D04 | 导出 OpenLayers 递归删除用户选中目录 | `MapBoard.Core/IO/Formats/OpenLayers.cs:141-145` | 已修（B0） |
| D05 | GeoJSON 导出对空几何直接 `.IsEmpty` 抛 NRE | `MapBoard.Core/IO/Formats/GeoJson.cs:103-104` | 已修（B0） |
| D06 | 简化用 `Parallel.ForEach` 并发写普通 `List` | `MapBoard.Core/Util/FeatureUtility.cs:383-391` | 已修（B0） |
| D07 | 瓦片下载线程直接改 ArcGIS Graphic/Overlay | `MapBoard.UI/Mapping/TileDownloaderMapView.cs:200-203` | **已随功能删除（B2）** |
| D08 | `ConfigureAwait(false)` 后在后台线程操作 GeometryEditor | `MapBoard.UI/Mapping/SelectionHelper.cs:367` | **已修（B7）**：去掉该 `ConfigureAwait(false)`；查询结果枚举也回到 UI 线程并分批让出，选择事件在 UI 线程触发 |

### P1 功能错误 / 静默失败（16）

| ID | 问题 | 位置 | 本轮处理 |
|---|---|---|---|
| D09 | FileGDB Multipoint 转换返回 null 几何 | `MapBoard.Core/IO/Gdb/FileGeodatabase.cs:343-353` | **已修（B6）**：新增 `ConvertMultiPoint`，多点图层不再整批丢要素 |
| D10 | 扩展加载空 `catch{}` 吞异常 | `MapBoard.UI/Util/ExtensionUtility.cs`（B5 后为 `catch (Exception ex)` + `AppLogging.LogError`） | **已修（B5）**：只补日志，界面行为不变 |
| D11 | 旧样式迁移空 `catch{}` 吞异常 | `MapBoard.Model/VersionTransition.cs:57-59` | **已修（B6）**：先算后写（异常时图层保持原样）+ `ModelLogging` 留痕 |
| D12 | 照片 EXIF 不读 Lat/Lon Ref，南/西半球坐标变正 | `MapBoard.Core/IO/Formats/Photo.cs:146-159` | **已修（B6）**：读 tag 1/3 的 S/W 定符号，度分秒统一按分子除分母 |
| D13 | 导入 GPX 返回值被丢弃，`features` 恒 null | `MapBoard.UI/Util/IOUtility.cs:391-399` | **已修（B8）**：改为接住 `ImportGpxAsync` 的返回值；0 要素时不显示“查看”按钮 |
| D14 | `ClearSelection` 空选择提前 return，`isClearing` 不复位 | `MapBoard.UI/Mapping/SelectionHelper.cs:207-214` | **已修（B7）**：改用 `try/finally` 复位，空选择与异常路径都复位 |
| D15 | 瓦片缓存层静态单例 DbContext 服务并发请求 | `MapBoard.Core/Mapping/CacheableWebTiledLayer.cs:33,41,97-99` | **已修（B2，随 CacheableWebTiledLayer 删除）** |
| D16 | 删除图层吞异常仍从列表移除 | `MapBoard.Core/Mapping/Model/LayerInfo/MapLayerCollection.cs:323-336` | **已修（B2，不再吞异常，改为回滚并提示）** |
| D17 | 图层加载失败只进 `LoadErrors`，图层消失不可操作 |  `MapBoard.Core/Mapping/Model/LayerInfo/MapLayerCollection.cs:221-229` （实际改动在 `MapLayerCollection.cs` 的 `GetLayersForSave`/`Clear`/加载循环） | **部分修（B6）**：加载失败的图层配置按原索引写回，不再“打开一次就永久丢”，也不会打乱压盖顺序；**“界面上看不见、也删不掉”这一半随 D63 在 B9 收口** |
| D18 | GPX 坐标/高程用时前区域格式解析 | `MapBoard.Core/IO/Gps/GpxSerializer.cs:238-239,251,393-394` | **已修（B6）**：读写两侧钉在不变文化，旧文件按时前区域回退解析并记日志 |
| D19 | 无时间戳 GPX 访问 `Time.Value`，空轨迹 `new double[-1]` | `MapBoard.Core/Util/GpxUtility.cs:84-85,102` | **已修（B2）** |
| D20 | GeoJSON 跳过空几何要素但不统计 | `MapBoard.Core/IO/Formats/GeoJson.cs:76-80` | **已修（B6）**：统计跳过数，写日志并在导出提示里告知 |
| D21 | 安卓 GeoShare `DispatcherTimer` 创建后从未 Start | `MapBoard.MAUI/Services/GeoShareService.cs:94-95` | **随功能删除（B2：GeoShare 已整删）** |
| D22 | 安卓轨迹保存异常被空 catch 吞 | `MapBoard.MAUI/Services/TrackService.cs:219-231` | **已修（B10）**：`Stop()` 不再空 catch，保存失败写 `Logs/track-errors.log` 并触发 `ExceptionThrown`（TrackView 弹「轨迹记录失败」）；`UpdateGpx` 里无意义的 catch+throw 也补了日志 |
| D23 | `layers.json` 被 Newtonsoft 直接解析，无损坏兜底 | `MapBoard.Model/LayerCollection.cs:65` | 已修（B0） |
| D24 | OpenLayers 失败被内层 catch 后仍提示“导出成功” | `MapBoard.UI/Util/IOUtility.cs:194-207,240` | 已修（B0） |

### P2 性能 / 稳定性隐患（19 条，其中 D43 与 D15 为同一处，去重 18）

| ID | 问题 | 桶 | 处理 |
|---|---|---|---|
| D25 | 侧栏 50ms `PeriodicTimer` + `while`（台账描述不完整：它同时是坐标/比例尺刷新与缩放滑块动作的**唯一消费者**，删了功能就停） | UI 生命周期 | **已修（B9）**：常驻循环换成「有请求才启动、队列空即停」的按需 `DispatcherTimer`；计算下沉到 `MapScaleCalculator` 纯函数 |
| D26 | GPX 图表 Timer 从不 Dispose | UI 生命周期 | **已随图表整删（B2）** |
| D27 | 瓦片缓存任务/PeriodicTimer 永不取消 | Core | **已修（B7）**：`XYZTiledLayer` 实现 `IDisposable`，刷盘循环持令牌可停；换底图、加载失败、关窗三条路径都显式释放 |
| D28 | 每张瓦片 new HttpClient + 同步读流（**描述已过时**） | Core | **已修（B7）**：实测 HttpClient 早已是每图层一个、读流是异步；真实浪费是**每张瓦片新建 `TileCacheDbContext`**。改为上下文池（`TileCacheDbContextPool`）+ 进程级共享 `SocketsHttpHandler`（每图层仍各自持客户端）+ Magick 解码移线程池 + `cacheDic` 封顶 2000 |
| D29 | 截图 `AllocHGlobal` 不释放（实际同一方法里 `Bitmap`/`Graphics`/`RuntimeImage` 也没释放，每次泄漏「宽×高×4」字节） | UI 导出 | **已修（B9）**：像素转换抽到 `MapBoard.Wpf.Imaging.BitmapSourceHelper`，全程托管缓冲 + GDI+ 自持副本，不再申请非托管内存；`ExportImageAsync` 用 `using` 释放返回位图。`RuntimeImage` 在 Esri 200.8.3 里没实现 `IDisposable`，只能等终结器（已注明） |
| D30 | 拼接 Bitmap/Graphics 不 Dispose | 下载器 | **已随功能删除（B2）** |
| D31 | 下载断点逻辑错误（暂停后重来） | 下载器 | **已随功能删除（B2）** |
| D32 | 导入瓦片缓存与静态 DbContext 同时写 | Core | **已修（B2，随 CacheableWebTiledLayer 删除）** |
| D33 | 图层属性变化同步整写 layers.json | Core | **已修（B2，只对会写盘的属性保存）** |
| D34 | Load/Reload 重复订阅事件 | Core | **已修（B7）**：真正的位置在 `MapLayerInfo.ApplyProperties`（先退订再订阅）与 `MgdbMapLayerInfo.GetTable`（匿名 lambda 改命名处理器）；`MapLayerCollection.Clear`/`LoadAsync` 与 `Model/LayerCollection` 的 Reset 也补了退订 |
| D35 | 四个地图视图 static Instances 只增不减（**数量过时，实为 2 个**） | UI | **已修（B7）**：两个 static 列表连同 `static BoardTask` 一起删除，改为可注入的 `IMapViewRegistry`（弱引用），视图 `Loaded`/`Unloaded` 登记与注销 |
| D36 | 右键图层菜单全量查询要素 | UI | **已修（B9）**：`GetAllFeaturesAsync` 从「构造菜单时」挪到「『地理分析』子菜单首次展开时」，保留“正在加载”占位与失败项 |
| D37 | OpenLayers 零宽范围算 Infinity | Core | 已修（B0） |
| D38 | 导入导出临时目录从不清理 | Core | **已修（B6）**：包导出/导入、FTP 临时包、OpenLayers 临时 kmz 都在 `finally` 里删（只删本次创建的，不动 `%TEMP%` 历史残留） |
| D39 | 属性表保存无 try/catch | UI | **已修（B8）**：`AttributeTableViewModel.SaveAsync` 用 `try/catch/finally`，失败时恢复按钮与未保存计数并弹提示 |
| D40 | `if (true \|\| rebuildFeature)` 强行跳过时间字段 | Core | **已修（B6）**：保留始终克隆，删死分支，克隆后按同一规则补 `CrtTime`/`MdfTime` |
| D41 | CSV 表头用 DisplayName、时间丢毫秒 | Core | **已修（B6）**：表头改字段名，时间固定 `yyyy-MM-dd HH:mm:ss.fff`；`CsvXY` 同模式一并改 |
| D42 | Shapefile `UpdateExtentAsync` 未 await（导出可能在包围盒回写前返回；空图层时 `extent` 为 null 会静默抛 NRE） | Core | **已修（B3）**：补 `await`，并对空图层的 null 加保护 |
| D43 | 单例 DbContext（CacheableWebTiledLayer）——**与 D15 同一处，本条不单独计数** | Core | **已修（B2，随 CacheableWebTiledLayer 删除）** |

D25~D43 中与“本轮不做性能专项”不冲突：这些都是正确性/生命周期缺陷，顺手在对应批次修，不另设性能优化目标。

> 待补条目：**D51 MAUI Popup 已知问题**——2026-12-01 平板手测已补现象与根此（与 D59 同源），**B10 已正式登记并修复**（见下表 D51）。

### P3 小问题（7）

| ID | 问题 | 位置 | 处理 |
|---|---|---|---|
| D44 | 停止下载后确认关闭要点两次 | `TileDownloaderWindow.xaml.cs:806-820` | **已随功能删除（B2）** |
| D45 | 照片预览临时文件泄漏 | `MapBoard.Core/IO/Formats/Photo.cs:55` | **已修（B6）**：改用随机名不再留 0 字节基文件，预览窗口隐藏/关闭时删除 |
| D46 | GPX 导出 PNG 的 Graphics/Bitmap 不 Dispose | `GpxWindow.xaml.cs:313-322` | **已修（B2，截图改用 ArcGIS 导出并释放资源）** |
| D47 | `MapScalePercent` 越界校验查错字段 | `MapViewSidePanel.xaml.cs:248-254` | **已修（B9）**：校验对象改成 `value` 并钳到 0~100，`NaN` 直接忽略；原来只有下限钳制、上限靠 ArcGIS 自身约束 |
| D48 | `IsSelected` 改值不发 PropertyChanged | `FeatureAttributeCollection.cs:37-48` | **已修（B6）**：改由 `SetProperty` 通知 |
| D49 | 查询前强制显示图层不恢复 | `QueryFeaturesDialog.xaml.cs:169` | **已修（B8）**：记下原可见性，`finally` 里恢复（并判空） |
| D50 | GPX 图表每点一个 Geometry + 每点一次 Dispatcher.Invoke | `TimeBasedChartHelper.cs:809-826` | **已随图表整删（B2）** |
| D52 | GeoJSON 两档导出的样式开关接反：带样式入口反而走了无样式实现、无样式入口写入了 `style` | `MapBoard.Core/IO/Formats/GeoJson.cs`（`ExportFeatureTableAsync`） | 已修（B0） |
| D53 | 启动期提示框全部弹不出来：`ShowLoadErrorsAsync` 在窗口渲染完成前调用 `CommonDialog.ShowErrorDialogAsync`，ContentDialog 拿不到窗口宿主而永久挂起；`CommonDialog.ShowAsync` 的静态 `CurrentDialog` 串行队列还会把后续提示（底图/图层加载错误）一起堵死，用户看不到任何数据隔离或加载失败提示。同类问题还存在于构造函数里的扩展加载失败提示、以及 `.mbmpkg` 文件关联启动时的“是否加载地图包”询问与“找不到文件”报错 | `MapBoard.UI/UI/MainWindow.xaml.cs`（`InitializeAsync` 调用点、构造函数、`LoadFile` 分支）、`libs/ModernWpf.FzExtension.dll`（`CommonDialog.ShowAsync`） | 已修（UI 自动化批次：三处全部改到 `ContentRendered` 之后显示，并补异常记录；文件关联启动路径新增命令行用例覆盖） |
| D54 | 中国坐标系转换不判境外：`WGS84ToGCJ02` / `WGS84ToBD09` 没有调用 `OutOfChina`，境外坐标同样被加偏移（量级数百米）；`ChineseCoordinateTransformation.OutOfChina` 已存在但全仓无人调用 | `MapBoard.Core/Util/ChineseCoordinateTransformation.cs:34-56` | **已修（B6）**：正算、反算四个方向都先判 `OutOfChina`（矩形口径，港澳台仍算境内），境外点原样返回、往返不漂移；锁死旧行为的用例已改写 |
| D55 | GPX 解析丢字段：① `LoadFromString` 用 `gpxNode["trk"]` 只取第一条 `trk`（写出侧是完整的），导入多轨 GPX 会丢轨迹；② trk 的子元素（`name`/`desc`）不解析，只读属性（`LoadTrack` 只遍历 `trackNode.Attributes`）；③ 文档级 `Description` 既不写出也不解析 | `MapBoard.Core/IO/Gps/GpxSerializer.cs:170-221`（解析）、`:264-274`（trk 解析）、`:299-359`（写出） | **已修（B2：多轨全部读取、trk 子元素与文档 desc 解析/写出）** |
| D56 | 启动期 6 条绑定错误：`ColorPicker.xaml` 的 `Background="{Binding Path=CurrentColor, Mode=TwoWay}"` 在 `SolidColorBrush`（源）与 `Brush`（目标）之间做 TwoWay 转换，没有默认转换器，运行期报 “Cannot create default converter to perform 'two-way' conversions” ×6（由 B1 的绑定诊断机制测得，见 `docs/refactor/baseline-bindings.json`）。功能上颜色仍显示，但 TwoWay 回写无效且刷错误日志 | `MapBoard.UI/UI/Component/ColorPicker.xaml:296` | **已修（B2，去掉 TwoWay）** |
| D57 | 批量删除慢：每次删除都整写 463 KB 的 `layers.json`（UI 线程，且触发它的是 `[JsonIgnore]` 的 `NumberOfFeatures`）、要素删除没有地理数据库事务、图层多选删除是 N 次串行 DDL、删除无重入抑制（连点 Delete 会并发） | `MapLayerInfo.cs`、`MapLayerCollection.cs`、`LayerCollection.cs`、`LayerListPanelHelper.cs` | **已修（B2）**：删除外包事务、写盘只对持久化属性、原子写、图层批删事务化、加删除闸；1/100/1000 耗时基线待手测（见 B2 计划） |
| D59 | MAUI 弹窗与提示的投机写法（B2 平板手测发现）：`PopupMenu` 用 `ListView + TextCell` 拼菜单、用 `Popup<int?>` + `TryClose` + 吞 `ObjectDisposedException` 处理关闭竞态、靠 `GetVisualTreeDescendants` 反查视觉树定位上下文、固定宽度 200，且 Popup 容器背景未透明导致**深色主题下白框套黑块**；全仓还有 **30 处**直接 `DisplayAlert`、**26 处**散落的 `ShowPopupAsync/ShowPopup/TryClose`、**119 处** `MainPage.Current`/`MainMapView.Current` 静态单例、**38 处** `async void`。属既有技术债，非 B2 引入（`PopupMenu.cs` 自 `2281b14` 未改动）。**根此已定位（2026-12-01 平板手测 + git 对比）**：dev 线 .NET 10 升级 `2281b14` 把 `CommunityToolkit.Maui` 从 11.2 升到 14.1，旧代码的 `Popup { Color = Transparent, Anchor = view }` 被删改成 `Popup<int?>` + `ShowPopupAsync(ppp, PopupOptions{PageOverlayColor})`——v2 版 API 移除了 `Anchor` 与容器 `Color`，于是弹窗**从“锚定在点击的控件旁”变成“屏幕正中”**，同时容器背景失去透明（深色主题白框）。用户 2026-12-01 明确要求把“居中”也作为待修点 | `MapBoard.MAUI/Views/PopupMenu.cs`、各 `Views/*.xaml.cs`、`Mapping/MainMapView.cs` | **已修（B10）**：升 `CommunityToolkit.Maui 16.0.0` + `Microsoft.Maui.Controls 10.0.110`；`PopupMenu` 改为共享层 `IPopupMenuService` + `MauiPopupMenuService`，用 `Margin` + `H/V=Start` 锚定触发控件（含下方放不下时上翻、左右/上下钳制），去掉 ListView/TextCell 与视觉树反查，卡片背景走 `AppThemeBinding`、弹窗容器透明；30 处 `DisplayAlert`/38 处 `async void`/119 处静态单例仍随 B11 收敛。人工冒烟见 `checklists/B10.md` |
| D51 | **MAUI Popup 已知问题（正式登记）**：菜单固定显示在屏幕正中（v2 删 `Anchor` 后）、深色主题容器白框、靠视觉树反查被点行、固定宽 200、关闭竞态靠吞 `ObjectDisposedException`。现象、根此与 D59 同源 | B10 前的 `MapBoard.MAUI/Views/PopupMenu.cs`（`PopupMenuAsync` 第 18/29 行、`Popup<int?>` 第 36 行、`ShowPopupAsync` 第 102 行、空吞异常第 108 行） | **已修（B10）**：与 D59 同批修复；预期行为=菜单贴着触发控件（列表场景为列表控件），点外/返回键取消，深色主题卡片外透明；验证步骤见 `checklists/B10.md` C 节（真机锚定/深色/点外关闭），绑定计数脚本只验绑定失败、不能替代视觉验证 |
| D58 | 自定义捕捉死代码与失效设置：`EditorHelper.cs:506` 无条件 `return` 使其后 43 行与两个辅助方法成为死代码，三个相关设置项实际永不生效；`AGENTS.md` 里“Ctrl+Shift+右键捕捉”的交互承诺随之失效 | `MapBoard.UI/Mapping/EditorHelper.cs`、`SettingDialog.xaml`、`Config.cs` | **已修（B2）**：删死链与三个设置项，吸附改由 Esri `GeometryEditor.SnapSettings` 内置能力提供，并同步改 AGENTS 的交互承诺；内置吸附的实际手感待手测 |
| D60 | 多点 shapefile 的 `.shp` 与 `.shx` 头部类型字节不一致：旧 EGIS 实现只能建“点”骨架，事后只把 `.shp` 第 32 字节改成 8，`.shx` 仍是 1（实测 Esri 写入要素后也不会修正），第三方工具做文件完整性检查会报不一致 | 旧 `MapBoard.Core/IO/Formats/Shapefile.cs`（`CreateEgisShapefileAsync` 的多点特例） | **已修（B3）**：新 `ShapefileSkeletonWriter` 对多点两个文件的类型字节都写 8；golden 测试对这一组保留一处说明性例外（其余字节仍逐字节比对） |
| D61 | 导出 shapefile 的包围盒只回填 `.shp` 头部，`.shx` 头部仍全 0；GDAL/QGIS 读图层范围时会看 `.shx` 头（`addFeatures` 只追加索引、不回填头部），于是图层范围被读成 (0,0)-(0,0)，“缩放到图层”落到空区域。注意这是从 EGIS 时代延续的既有缺陷，非 B3 引入 | `MapBoard.Core/IO/Formats/Shapefile.cs`（`UpdateExtentAsync`） | **已修（B3，阶段四验证发现）**：同时回填 `.shp` 与 `.shx` 第 36 字节起的 32 字节（规范要求两文件头除文件长度字段外一致）；单测断言两文件包围盒逐字节相同；导出产物经 `ogrinfo` 复验范围正确 |
| D62 | `CommonDialog.ShowAsync` 的串行队列在异常时不释放：前一个对话框的 `base.ShowAsync()` 抛异常（典型场景是宿主窗口已关闭）后，`ShowTask` 与静态 `CurrentDialog` 都不会被清空，之后**所有**提示都会永久卡在 `await CurrentDialog.ShowTask` 上——与 D53 是同一类病灶的第二个坑 | `MapBoard.Wpf/CommonDialog/CommonDialog.cs`（B5 前在 `libs/ModernWpf.FzExtension.dll`） | **已修（B5）**：`ShowAsync` 用 `try/finally` 清 `ShowTask` 与 `CurrentDialog` |
| D63 | 加载失败的图层在界面上完全消失：用户既看不到它、也无法手动删除，只能等下次启动再失败一遍（B6 修 D17 时只做到“配置不丢”，可见占位需要界面改动） | `MapBoard.Core/Mapping/Model/LayerInfo/MapLayerCollection.cs`（`UnloadedLayers`）+ `MapBoard.UI/UI/LayerListPanel*` | **已修（B9）**：`UnloadedLayers` 改成带变更通知的可观察集合（`UnloadedLayerEntry`：原索引 + 配置 DTO + 错误摘要），新增 `RemoveUnloaded`（只删配置、不删表）；图层列表把它们作为灰显占位插进列表、禁止选中、只提供「删除」 |
| D64 | `FeatureAttribute.Value` 的 setter 对 Integer/Float/Date/DateTime 直接强转，属性值为 null 时抛 NRE——于是 `FeatureAttributeCollection.Empty()` 对任何非文本字段都崩（属性表“新增一行”就走这条路） | `MapBoard.Model/FeatureAttribute.cs`（`Value` 的 setter） | **已修（B6，复核第 1 轮顺带发现）**：空值按 null 写入各 typed 字段 |
| D65 | GPX 视图的多选修饰键算而不用：`GpxMapView` 里按 Ctrl/Shift 算出 `multiple` 后从未使用，GPX 点实际不支持多选，与界面提示不符 | `MapBoard.UI/Mapping/GpxMapView.cs`（点识别分支） | **本轮不修（B7 登记）**：属交互语义变更，留 B8/B9 一起定；B7 的 12 条快捷键清单只覆盖主地图 |

> **B8 新登记（2026-12-02）**：**D66** GPX 工具箱复用的侧栏注入 `GpxMapView`，点“地图选点”抛异常、RoutePanel“导入”传 null 图层集合——**已修（B8）**：`ExtensionPanelBase.SupportsMapPicking` + 按钮隐藏；**D67** 属性表 `isLoaded` 先置真再 `await`，失败后缓存里留空白实例——**已修（B8）**；**D68** `SelectFeatureDialog`/`ShowImageDialog` 事件不退订、`owner.Closing` 每次重挂——**已修（B8）**；**D69** `SelectionBar` 删除按钮的 `IsEnabled` 绑定被代码赋值覆盖——**已修（B8）**；**D70** `SearchPanel`/`ReGeoCodePanel` 半径钳制被 setter 最后一行覆盖——**已修（B8）**；**D71** 三个扩展面板的 `Overlay.ShowPois/ShowRoutes` 返回 Task 被丢弃——**已修（B8）**；**D72** `ShowImageDialog` 的 `owner.Closing` 匿名 lambda 每次重开再挂一个——**已修（B8）**，与 D68 同源、合并登记，编号保留不复用；**D73** 死代码 `AutoPopulateAll`、`AttributeTableDialog.AddButton`、`DefinitionExpressionDialog.ArcMap_BoardTaskChanged`——**已删（B8）**；**D74** `SettingDialog.xaml:260` 绑定的 `grd` 不存在——**已修（B9）**：改绑设置页 VM 的 `BaseLayers.SelectedItem`（`grd` 在 `BaseLayersPanel` 自己的名字域里，跨 UserControl 的 `ElementName` 本来就解析不到，删除按钮此前恒可用）。

> **B9 新登记（2026-12-02）**：**D75** `ExtensionUtility.HttpGetAsync` 每次请求 `new HttpClient()` 且从不释放（与 B7 修掉的瓦片层是同一个毛病，B7 漏了这一处）——**已修（B9）**：改进程级共享客户端，超时交给每次请求的 `CancellationTokenSource`，User-Agent 改用每请求的 `HttpRequestMessage.Headers`（不再往共享客户端的 `DefaultRequestHeaders` 里累积）；**D76** `Config` 用 `static readonly string path = FolderPaths.ConfigPath` 做字段初始化，导致「碰到 Config 这个类型」就会触发 `FolderPaths` 的静态构造函数（建目录、读环境变量），单测里连 `new Config()` 都不敢写——**已修（B9）**：路径改成属性，只有 `Instance`/`Save` 才求值。 **D77** 设置页的「暗色」主题写进去的是 `-1`，而消费方只认 `0/1/2`（`-1` 落到 `ElementTheme.Default`），所以选暗色在亮色系统上完全不生效；反过来把 `config.json` 按注释改成 `2` 又会让打开设置页时 getter 抛 `ArgumentOutOfRangeException`——**已修（B9，复核发现）**：统一写 `2`，读的时候兼容旧的 `-1`。

> **B10.1 处置（2026-12-02）**：
>
> - **D78（状态栏透明）——部分达成**。已换成 `WindowCompat.SetDecorFitsSystemWindows(window,false)` + `ViewCompat.SetOnApplyWindowInsetsListener`（`Platforms/Android/SafeAreaService.cs`），状态栏因此透明、地图透过状态栏可见（真机截图确认，原来的纯黑带消失）。**但 MAUI 10 的页面内容仍被系统 inset 24dp/16dp**：即便加了 `ContentPage.SafeAreaEdges="None"`、在内容容器上消费掉 insets、并清掉整棵视图树的 `FitsSystemWindows`，`uiautomator` 实测页面仍是 `[0,60][2880,1760]`。当时只做到“窗口层 edge-to-edge”——页面仍被 MAUI 的 Layout 按系统栏补了内边距（页面从 y=60 开始），所以那一版布局侧没有再加 `SafeArea.Top/Bottom`；后来改用 `SafeAreaEdges="None"` 让页面从 y=0 开始，布局侧才按 `SafeArea` 补一次（见下方追加说明）。后续若要彻底，需要改 MAUI 页面结构或换 Shell，属独立课题。**2026-12-02 追加**：给页面与各 Layout 加 `SafeAreaEdges="None"` 后，页面已从 y=0 开始（平板实测 `[0,0][2880,1800]`，原来 `[0,60]`），但**状态栏那条黑底仍在**——把主题 `android:statusBarColor` 改成亮绿做对照，条纹依旧是黑的，说明 targetSdk 35+ 下系统直接绘制、颜色设置（主题与 `SetStatusBarColor`）全部被忽略。旧版看着透明是因为它那代 MAUI 没有这套处理。**状态栏剩余问题（底色、地图是否真铺到栏后、以及可否用自绘覆盖的 hack）整体转到 B10.2。**
> - **D79（XAML 弹窗白框）——已修**：`SettingPopup`、`LayerQueryPopup`、`LayerStylePopup`、`AttributeListPopup`、`AttributeTablePopup`、`ProgressPopup` 全部删除，改成原生对话框（`Views/Hosting/NativeDialogHost.cs`）与原生进度框（`Services/NativeBusyIndicator.cs`），默认 `PopupOptions.Shape` 的白框根此随之消失。菜单改成 `Android.Widget.PopupMenu` / Material 列表对话框（`Services/Menus/NativeMenuService.cs`），共享层的 `IPopupMenuService`/`PopupMenuPlacement`/`PopupMenuRequest`/`PopupMenuItem` 与 17 条定位单测一并删除。
> - **D80（新登记）**：原生菜单与对话框的深浅色跟随 Activity 主题。时前 `MyAppTheme` 只继承 `Maui.SplashTheme`，真机深色系统下实测已是深色（Material 对话框深灰、系统下拉菜单深色），但**浅色系统下的表现尚未验证**，需要在阶段四切主题确认；若发现白底配深色文字错配，需补 `values-night` 或在 `MainActivity` 里按 `RequestedTheme` 显式选主题。
> - **D81（新登记，已修）**：轨迹面板“打开就空、重启能回来”的根此是三条叠加——①`ListViewRenderer.OnLayout` 的 NPE 被全局处理器吞掉后列表无法自愈；②`OnPanelOpened` 只在 `GpxFiles.Count == 0` 时加载，集合非空就再也不刷；③`LoadGpxFilesAsync` 枚举与单文件解析的空 catch 把失败静默掉。现已改成 `CollectionView`、每次打开都刷新、失败计数写状态行，并加“刷新”入口。
> - **D82（新登记，已修）**：侧栏顶部留白被计两次（页面本身已在状态栏之下，又按“状态栏高度 + 4”补了一遍，真机多出约 24dp）。现由 insets 监听统一提供 `SafeArea`，布局侧只保留基础内边距。
> - **D83（已知限制）**：属性表列宽按“对话框宽 − 选择列 64 − 间距”在字段间均分，字段很多时列会变窄，没有横向滚动（横向滚动需要外层的横向 `ScrollView`，会破坏纵向虚拟化，本批按“不嵌滚动”取舍）。

> **B10 新登记（2026-12-02）**：**D78** 安卓状态栏透明在 Android 15 / targetSdk 35+ 失效：`FLAG_LAYOUT_NO_LIMITS` + `Window.SetStatusBarColor(Transparent)` 被系统忽略，页面内容被排在状态栏下方，露出窗口黑底。真机对照确认**不是 B10 引入**（2026-05-06 安装的旧版同样表现），**暂缓**（后续安卓细节批，暂名 B10.1，暂不排期）：改用 `WindowCompat.SetDecorFitsSystemWindows(window,false)` + insets 控制器，并核对侧栏 `SidePanelPadding` 是否与系统栏重复。**D79** 阶段四真机发现：`SettingPopup` 等 XAML Popup 在深色主题下仍有一圈浅色边框（默认 `PopupOptions.Shape` 描边/容器背景），菜单已修但 XAML 弹窗未统一——**暂缓**（安卓细节批，暂名 B10.1，暂不排期）。**D51** 已在本批正式登记并修复（见 P3 表）；D59 的 30 处 `DisplayAlert`、38 处 `async void`、119 处静态单例仍留 B11。

> **B11 处置（2026-12-03）：**
> - **D59（安卓弹窗/提示的投机写法）已收口。** 8 个手写 INPC ViewModel 迁入 `MapBoard.Presentation/ViewModels/Mobile/`（新增页面/标签/对话框共 12 个 VM）；`MainPage.Current`（35 处）与 `MainMapView.Current`（73 处）改为 `IMobileShell`/`IMapViewAccessor` 注入，`MainMapView.instances`/`currentStatus`、`MobileConfig.Instance`、`TrackService.Current`/**静态事件**、`MenuService.Instance`、`NativeBusyIndicator.Instance`、`SafeArea` 静态类、`App.Services`、`ProgressPopup` 静态门面全部删除；`DisplayAlert` 28 处与 `DisplayActionSheet` 3 处归零，改走 `IDialogService`（新增 `ShowActionSheetAsync`）。`MauiProgram` 从 0 注册变为全量 DI（14 个服务 + 7 个 VM + `MainPage`）。
> - **D83（属性表无横向滚动）——已修（采用 Q12A 兜底方案）**：列宽设下限 120dp；表头与表体放进同一个二维滚动容器（外层横向、内层纵向的 `ScrollView`），两轴共用一份内容，列天然对齐、不需要手写滚动同步。模拟器实测表头与各行列坐标一致（uiautomator bounds 验证）。**取舍**：表格在代码里按当前页行构造，行不再虚拟化；分页默认 50 条（上限 1000），此取舍按 Q12B 的预案记录在 [checklists/B11.md](checklists/B11.md)。
> - **D85（横屏挖孔靠隐式内边距）——已修**：`Platforms/Android/SafeAreaService` 同时读 `SystemBars()` 与 `DisplayCutout()` 并取每侧最大值；所有 MAUI XAML 的布局元素显式 `SafeAreaEdges="None"`（不再让 MAUI 自动补半份）；`ApplySafeArea` 改成四边各补一次，并加屏幕圆角左右余量 8dp。
> - **B11.1（已修，2026-12-03）**：桌面侧静态访问点清零——`AppServices` 63 处改构造注入 + `WindowFactory`/`DialogFactory`；`Config.Instance` 54 处改 `Config.Load(configPath)` + `ISettingsService` 注入（`ExtensionUtility` 改 DI 单例 `ExtensionService`）；`FolderPaths` 52 处改 `IFolderPaths` 实例注入（`DesktopFolderPaths`/`MobileFolderPaths`）。源码守卫三 token 归零（§9 AGENTS）。阶段四验证：全量单测 818、`verify.ps1` 10/10、`verify-ui` 13/13、五步冒烟与双端端到端通过；并修掉设置页绑定崩溃（D89）。
> - **D86（B11 发现，**B11.1 已修**）**：`GpxSerializer.LoadMetadatasFromFileAsync` 对“紧凑”GPX（`<gpx><metadata>` 之间无空白）会漏读 `<metadata>`：`ReadStartElement("gpx")` 后直接 `ReadAsync`，判断不到 metadata 分支。B11.1 改成 `MoveToContent + LocalName + XElement 子树`，并一并修掉同一状态机的紧凑子元素、`creator` 属性、自闭合 `<metadata/>`、`<author><name>` 四类同源缺陷；`GpxMetadataLoaderTests` 13 条覆盖；安卓轨迹列表补“无 `<time>` 时保留文件时间”的回退（`GpxFileItem`，另 +2 条 VM 测试）。
> - **D87（B11.1 发现，未修）**：带命名空间前缀的 GPX（`<gpx:gpx>` / `<gpx:metadata>`）在 `GpxSerializer.LoadFromString`（桌面导入/GPX 工具箱）里按限定名匹配不到根或元素，表现为“没有找到gpx元素”或丢轨迹。元数据加载器在 D86 修复后已按 `LocalName` 判断根与 `metadata`，前缀化元素可读；仍读不到的是**前缀化的 `creator` 属性**（`GetAttribute("creator")` 按限定名匹配）。修复要同时改两条解析路径，不在 D86 范围，登记留给后续批次。
> - **D88（B11.1 发现，未修）**：`GpxSerializer.LoadSegment` 对同一 `trkpt` 下同名的多个扩展子元素直接 `extensions.Add`，重复键会抛 `ArgumentException`，整个文件被计为“无法读取”。属既有解析健壮性问题，登记留给后续批次。
> - **D89（B9 引入，B11.1 阶段四已修）**：`SettingDialog.xaml` 的 `ProgressBar.Value` 默认双向绑定到只读属性 `CacheImportProgress`，打开设置对话框时 WPF 抛 `XamlParseException` 直接终止进程（表现为“点设置无反应，进程消失”）。B9 迁移设置页时引入，此前没有任何自动化会打开该对话框，B11 与本批阶段二/三均未暴露；B11.1 阶段四桌面 E2E 发现并改为 `Mode=OneWay`，修复后全链重跑通过。
> - **已知例外**：MAUI 由 XAML/框架实例化的对象（地图控件、原生对话框宿主、平台服务回调）拿不到构造注入，统一经 `MapBoard.MAUI/Services/CompositionRoot`（每次读框架的 `IPlatformApplication.Current.Services`，不保存静态字段）解析；这是 MAUI 的硬边界，共享层禁止出现服务解析。

> **B10.2 处置（2026-12-03）：D78 已销号。** 探针实验（一次构建同时把页面根 Grid 染洋红、`windowBackground` 染青、`SetStatusBarColor` 染绿）判定色带来源是**页面背景**——`MapPage.xaml` 里包裹 `MainMapView` 的 Grid 漏写 `SafeAreaEdges="None"`，MAUI 10 按默认 `Container` 给它补了 136px 顶部内边距，地图整体被顶到状态栏下方。补上该属性后地图从 y=0 起铺到状态栏后（模拟器 API 36 实测：深/浅主题、竖/横屏、横屏左侧 136px 挖孔、面板单次留白、底栏逐像素均通过；新增像素断言脚本正向 97.8% / 负向对照 0.0%）。**此前“targetSdk 35+ 系统直接绘制黑色状态栏”的判断不成立**——那条色带一直是应用自己的页面背景。真机目视 ⏳（本批按用户裁决只用模拟器验收）。**D84（阶段二复查新登记，已修）**：8 个面板/浮条容器（`cTrack`/`cSearch`/`cEdit`/`track`/`ftp`/`layer`/`baseLayer`/`import`）漏写 `SafeAreaEdges="None"`，MAUI 10 自动补一次系统栏内边距、`ApplySafeArea` 又补一次，侧栏顶部双倍留白（实测「图层」标题 `top=304px`，应为 168px）；补上 `None` 后复测 168px，并加结构化 XAML 守卫（复核后扩为 11 条，含容器清单一致性）。**D85（阶段三复核新登记，已知限制）**：横屏左侧 136px 挖孔下，侧栏内容实测未进入挖孔带（标题/列表行 x=157），但让开来自 MAUI 给内层 Layout 的自动 Container 内边距，不是 `ApplySafeArea`——`SafeAreaService` 只读 `SystemBars()`（不含 `DisplayCutout`）、`ApplySafeArea` 也不用 `Left/Right`。属脆弱点，本批不展开：要把内层 Layout 也改 `None` 并显式补左右安全区，需单独评估。**未来批次的坑**：当前横屏左让开依赖这些内层 Layout 保持默认 `Container`；若以后为消双倍留白把它们也改成 `None`，必须同时补左右安全区（且 `SafeAreaService` 要把 `DisplayCutout` inset 读进来），否则横屏挖孔会遮挡内容。

## B. MVVM 覆盖白名单（桌面 46 个 XAML − 4 个资源字典 = 42 个视图；扣除 B2 删除的视图后 37 个，其中 32 个迁移【B6 8 + B8 18 + B9 6】+ 5 个不迁移；安卓另有 18 个 XAML）

| 批次 | View | 迁移类型 |
|---|---|---|
| B6 样板 | BufferDialog、CoordinateTransformationDialog、CopyAttributesDialog、SelectLayerDialog、SmoothDialog、ItemsOperaionErrorsDialog、QuerySqlBuilderDialog、OverlayAnalysisDialog（8 个） | Dialog VM + IDialogService |
| B8 | AddWmsLayerDialog、CreateLayerDialog、ExportLayerDialog、AttributeTableDialog、DefinitionExpressionDialog、FeatureHistoryDialog、SelectFeatureDialog、ShowImageDialog、QueryFeaturesDialog、SearchPanel、ReGeoCodePanel、RoutePanel、AttributesBar、EditionBar、GetGeometryBar、MeasureBar、SelectionBar、GpxWindow 外壳（18 个） | Dialog/Panel/Bar VM + 服务（**已完成**，见 [B8 计划](2026-12-B8-plan.md)） |
| B9 | SettingDialog、BaseLayersPanel、LayerListPanel、LayerSettingPanel、MapViewSidePanel、MainWindow（6 个；原列的 SplashWindow 与 App 改归“不迁移”） | Panel/Main VM + INavigator（**已完成**，见 [B9 计划](2026-12-B9-plan.md)） |
| B2 删除 | BrowseSceneWindow、GpxBrowseWindow、TileDownloaderWindow、BoundaryInputTable、ImportTableDialog（5 个；`ImportTableDialog` 是零调用死窗口，原误列入 B8） | 功能整删 |
| B10/B11 | MAUI 18 个 XAML（现有 11 个 VM 并层或规范化） | 安卓 VM |
| 不迁移 | ColorPicker、ColorPickerTextBox、AdvancedColorPickerDialog（控件自绘）、SplashWindow（启动窗，独立 STA 线程 + 静态工厂，没有可绑定状态）、App（`Application` 生命周期；启动编排已抽到 `INavigator`）（共 5 个；`TimeBasedChartHelper` 已在 B2 整文件删除） | 保留 code-behind（边界见计划 §3.3） |

## C. 功能删除面（B2）

- **三维（7 删 / 约 17 改，B2 实际清单）**：删 `BrowseSceneView.cs`(61)、`BrowseSceneWindow.xaml(.cs)`(30/48)、`SceneDrawHelper.cs`(755)、`GpxBrowseWindow.xaml(.cs)`(188/348)、`Model/BrowseInfo.cs`(85)；改 `BaseLayersPanel.xaml.cs`、`RoutePanel.xaml.cs`、`ExtensionPanelBase.cs`、`MainWindow.xaml(.cs)`、`MapViewSidePanel.xaml.cs`（5 处 `is SceneView` 分支）、`GeoViewHelper.cs`（3 处）、`Config.cs`（4 个字段）、`SettingDialog.xaml`（高程组）、`Core/TrackInfo.cs`（`GetSceneProperties`）、`IMapBoardGeoView.cs`（注释）。
- **瓦片下载拼接器（15 删 / 10 改）**：删 `TileDownloaderWindow`、`BoundaryInputTable`、`TileDownloaderMapView`、`DownloadStatus`、`TileDownloaderTitleConverter`、`Core/Util/NetUtility.cs`、`Core/Util/TileLocationUtility.cs`、`ProjectInfo/DownloadInfoExtension/TileInfoExtension`、`DownloadInfo/TileInfo/TileSourceCollection`；改 `App.xaml.cs:19,127`、`MainWindow.xaml(.cs)`、`SettingDialog`、`Converters.xaml:15`、`Config.cs:320-368`、`FolderPaths.cs:49-52,85,96,108`、包引用与中央包（EmbedIO）。
- **不可删**：`XYZTiledLayer`、`TileCacheDbContext/Entity`、`GeoViewHelper` 底图链路。（`CacheableWebTiledLayer` 原列为“不可删”，B2 实测确认是死代码并已删除。）
- **GPX 工具箱**：保留 识别点/轨迹、点表格增删改、连接轨迹、导出 GPX、导出截图；去掉 3D 游览/录制、多轴图表（速度+高程+联动）、XY 平滑与高程编辑、图表装饰；`GpxMapView` 由 `SceneView` 改 `MapView`（`ScreenToLocationAsync`→`ScreenToLocation`，`Camera.Z`→`UnitsPerPixel`）。

## D. 内存泄漏链（8 条，B7/B9 收口）

| ID | 链条 | 位置 |
|---|---|---|
| L1 | `MainMapView.instances` static → MainMapView → ArcGIS 图层 → 原生 MGDB 句柄 | `MapBoard.UI/Mapping/MainMapView.cs:43,62` |
| L2 | `Config.Instance.PropertyChanged` 订阅不退订 → 地图/面板/窗口 | **已修（B9）**。实测只有 `LayerListPanel.xaml.cs:50` 是真泄漏（面板迁 VM 后订阅改挂在 VM 上，`Dispose` 时退订）；`MainMapView.cs:74` 那条在 `Teardown()` 里已正确退订；台账原列的 `MainView.cs:73` **该文件从来不存在**，`MapViewSidePanel.xaml.cs:51` 与 `TileDownloaderMapView.cs:82` 已在 B2 删除 |
| L3 | 20Hz `PeriodicTimer` 在 `async void` 死循环，Dispose 永不执行 | `MapViewSidePanel.xaml.cs:209-230` |
| L4 | GPX 图表 `System.Threading.Timer` 无 Dispose | `TimeBasedChartHelper.cs:36,78-93` | **已随图表整删销号（B2）** |
| L5 | 已关闭对话框被图层反向引用（`Unattached` 不退订） | `LayerDialogBase.cs:35-39,73-78` |
| L6 | 瓦片图层被永不取消的后台任务钉住 | `XYZTiledLayer.cs:148-151,185` |
| L7 | 编辑历史 `Histories` 无上限 | `MapLayerInfo.cs:256,461-465` | **已修（B2，上限 20 条）** |
| L8 | 扩展 `Assembly.LoadFile` 重复加载、静态列表只增 | **已修（B9）**：按 DLL 全路径记账（`loadedDlls`），失败的不进集合、下次调用重试（`failedDlls`）；「能否搜索」与「要不要重试」拆成两个标记；`all` 初始化（`All` 不再 NRE）；加载加锁；`HttpGetAsync` 改用进程级 `HttpClient`（原来是每请求 new 且不释放，见 D75） |

## E. 测试样本与数据隔离

- 现成样本：`%LocalAppData%\MapBoard`（约 129 MB：`Data/layers.geodatabase` 120 MB、`Backup/20260213_162926.mbmpkg`、`config.json`）。**含真实数据与 API token，只做本地副本，不进仓库。**
- 手测隔离：**完整程序目录副本**——把构建输出（exe + 依赖 + `res`）整体复制到仓库外目录，副本里放 `CONFIG_HERE`，从副本启动。原此：`App.xaml.cs:101` 启动时无条件 `Directory.SetCurrentDirectory(ProgramDirectoryPath)`，便携路径相对 **exe 目录**解析，`Start-Process -WorkingDirectory` 无效；副本缺 `CONFIG_HERE` 会走 `%LocalAppData%` 写真实数据。手测前先校验 `Directory.GetCurrentDirectory()` 等于副本目录，再用 `restore-testdata.ps1` 还原副本内 `config.json`/`Data`/`Backup`。**真实 `%LocalAppData%\MapBoard` 不做任何写入。**
- 需要补造的样本：旧版 Shapefile 工程（旧格式迁移路径）、坏 `.mbmpkg`（缺 `layers.json`/截断 zip）、空几何图层、非 ASCII 字段名图层。
- 比对字段清单（固定）：图层名与顺序、字段名与类型、几何类型、样式与符号、定义查询、坐标系。
- 启动方式：直接启动**副本目录里的 exe**（不要用 `Start-Process -WorkingDirectory` 指别处——程序启动后会把 CWD 设成 exe 目录，路径以 exe 目录解析）。

## F. 手测清单落点

每批的手测清单放 `docs/refactor/checklists/B<N>.md`，由该批计划阶段产出、验证阶段勾选，作为“发布测试”的输入。固定要覆盖的跨批清单：

- 启动与关闭：冷启动、加载旧工程、编辑保存、退出备份、重启主窗口。
- 图层：增删改排序、样式、标签、定义查询、属性表、批量操作。
- 地图交互：快捷键（Enter/Esc/Delete/Ctrl+Z/Ctrl+Shift+Z/Ctrl+Y/Ctrl 多选/Shift 多选/Alt 反选/绘制起止/取消；原“Ctrl+Shift+右键捕捉”已在 B2 随死代码移除，吸附由 Esri 内置 SnapSettings 提供）。
- 导入导出：SHP/MGDB/mbmpkg/KML/GeoJSON/CSV/GPX 各一次 round-trip。
- 扩展：`Extension.*.dll` 存在与缺失两种情况都能启动、失败有可见提示。
- 安卓：安装启动、轨迹记录、地图浏览、Popup 交互。

## G. EGIS 内化（B3）· **已完成（2026-12-01）**

**实际使用面**（全仓扫描确认）：

- 只有 `MapBoard.Core/IO/Formats/Shapefile.cs` 真正引用 EGIS：`CreateEgisShapefileAsync` 调 `ShapeFileWriter.CreateWriter(folder,name,type,fields)` → 立即 `Close()`，**仅创建空 shp/shx/dbf 骨架与字段表**；要素由 Esri `ShapefileFeatureTable.AddFeaturesAsync` 写入；`.prj`/`.cpg` 由 MapBoard 手写；Multipoint 靠改 `.shp` 第 32 字节为 8。
- 用到的 EGIS 类型只有：`ShapeFileWriter`、`DbfWriter`（内部）、`DbfFieldDesc`、`DbfFieldType`、`ShapeType`。**`DbfFieldDesc`/`DbfFieldType` 定义在 `ShapeFile.cs`（约 13550/13556 行），必须先抽出再删文件；`DbfFieldDesc` 是 `unsafe struct`。**
- `MainWindow.xaml.cs` 只有死 `using EGIS.ShapeFileLib`（B3 已删除）；**更正**：本条最初还写了 `MobileGeodatabase.cs:1` 也有死 using，但 B2 时该文件已无 EGIS 引用（实测全仓仅 2 处 `using EGIS`）。`Package.cs`/`MgdbMapLayerInfo.cs` 的 `ShapefileFeatureTable` 是 **Esri** 类型。
- `EGIS.Projections` 在 MapBoard 侧零引用（硬编码 `proj_6_1.dll`、仓库无该 DLL）；`EGIS.ShapeFileLib` 内部有 12 处使用，随整库一起删除。
- `EGIS.ShapeFileLib` 共 21 个文件、约 2.4 万行；writer 的 `AddRecord` 记录写入、`ShapeFile` 读取、渲染/几何/`NativeMethods` 全部不用。

**需要的范围（方法级裁剪）**：`ShapeFileWriter` 里只有“建空 shp/shx/dbf + dbf 字段表 + Close 回填头部”这条路径（约 300~400 行），**丢弃** `AddRecord` 系列（用到 `PointF`）、`CreateWriter` 里依赖 `ShapeFile`/`DbfReader` 的重载；`DbfWriter`（约 250 行）保留；`PointD`/`RectangleD` **不在必需清单内**（`RectangleD` 依赖 `SizeD`、二者都带 `System.Drawing` 成员——若走自写方案则完全不搬）。

**许可**：`EGIS.ShapeFileLib` 有 13 个源文件带 **LGPL-3.0** 头；**D5 已定为 A（自写骨架 writer，不搬源码）**，故无许可负担；仅在将来改选 B 时才需保留版权头、附 LGPL-3.0 全文与来源说明、在 README/安装包声明组件与源码获取方式。

**同时删除**：`EGIS.ShapeFileLib`、`EGIS.Projections` 两个工程、sln 条目、两个 csproj 的 `ProjectReference`、`geomutil_lib.dll`/`geomutil_libx64.dll`、`MainWindow.xaml.cs` 一处死 `using`。

**验收**：删除前用旧实现生成**合成 fixture 的 golden 产物**（Q4 裁决：以 base64 常量落在测试源码里，仓库不放二进制样本）；新 writer 产出与 golden 逐字节/逐字段比对（不依赖 ArcGIS）；应用内导出后用 GIS 工具打开、再导回 round-trip 一致；专项覆盖 Multipoint `.shp` 第 32 字节、`.prj`/`.cpg`、非 ASCII 字段名截断为 10 字符。

**B3 执行结果（2026-12-01）**：

- 新增 `MapBoard.Core/IO/Formats/ShapefileSkeletonWriter.cs`（约 240 行；纯托管、同步、不依赖 `System.Drawing`/unsafe/P-Invoke），替换 `CreateEgisShapefileAsync`；导出编排（字段截断/去重、属性值域校验、Esri 写要素、回填包围盒）仍留在 `Shapefile.cs`。
- 顺带删除 4 个无调用者成员与 `GetDefaultLength`；修 D42；`WriteDoubleBE` 改名 `WriteDoubleLE`；抽出 `BuildExportFields` 供单测。
- **golden**：删 EGIS 前用旧实现采集 6 组骨架（点/线/面/多点；5 种字段类型；8 字段表；10 字符字段名；非 ASCII 字段名另有一条独立用例、不比对旧字节），以 base64 常量落在 `MapBoard.Tests/IO/ShapefileGoldenData.cs`；新 writer 与 golden **逐字节一致**，唯一有意偏离是多点 `.shp/.shx` 类型字节都写 8（D60）。
- 单测 42 条：31 条纯托管字节/结构/边界 + 6 条字段整理 + 5 条 Esri round-trip（测试宿主实测可加载 ArcGIS 原生运行时）。
- 删除面全部落地：31 个跟踪文件、sln 68 行、Core/UI 两个 `ProjectReference`、`MainWindow.xaml.cs` 死 using；`verify.ps1` 8 工程通过、0 跳过（警告基线一次性记录了 B2 以来的累计下降：UI 2、MAUI 148；与本批删 EGIS 无此果关系）。
- 详见 [B3 计划](2026-12-B3-plan.md)、[B3 手测清单](checklists/B3.md)。

## H. FzLib 核心迁移（B4）· **已完成（2026-12-01）**

**实际使用面**（全仓扫描 + 反射核对旧 DLL）：

- 78 个 `.cs` 带 `FzStandardLib` 的 using，**真正用到旧 API 的只有 6 类**：`FzLib.Program.App`（14 处 / 7 文件）、`IJsonSerializable` + `JsonSerializationExtension.Save`/`SetIndented`（5 处 / 3 文件）、`IO.FileSystem.GetNoDuplicateFile`（1 处）、`Collection.DictionaryExtension.AddOrSetValue`（1 处）、`Notify`/`SetValueAndNotify`/`TaskExtension.TimeoutAfter`/`LoopExtension.ForEach`（67 处 / 31 文件，其中 1 处是 `List<T>.ForEach` 实例方法，其余只换 using）。
- 其余 35 个文件只有一行 `using FzLib;`（旧库根命名空间），以及 7 条 `FzLib.Collection`、3 条 `FzLib.IO`、3 条 `FzLib.DataStorage.Serialization`、1 条 `FzLib.DataAnalysis`、2 条静态 `SimplePipe`、3 条 `FzLib.Program` 的死 using（合计 54 条）。

**替代方案**：NuGet `FzLib 3.3.6`（Apache-2.0，net8.0 资产）+ 三个最小本地实现——`MapBoard.Core/IO/FileNameHelper.GetNoDuplicateFile`（逐字复刻、序号从 2 起）、`Kml.cs` 用字典索引器、两个 `Config` 各自直写 Newtonsoft（导出设置按 Q4=B 改为缩进）。**不建兼容层工程。**

**硬约束**：`libs/FzStandardLib.dll` **本批不能删**——`FzCoreLib.Windows`/`ModernWpf.FzExtension` 在程序集级引用它，且 `FzCoreLib.Windows` 的 `SingleInstance`（桌面单实例实现）内部用它的 `SimplePipe`；5 个类型的签名含该类型。本批只摘掉我们代码的直接引用，**物理删除统一到 B5**（连同其余 4 个 DLL）。

**验证**：四个工程 0 错误；`MapBoard.dll`/`Core.dll`/`Model.dll` 的引用表已无 `FzStandardLib`、改为 `FzLib`（单测 `FzLibDependencyTests` 覆盖）；全仓旧 using/旧 API 残留 = 0；`Generation/Debug` 仍有 `FzStandardLib.dll`（由 `FzCoreLib.Windows` 依赖带出），APK 资产已无它；新增 14 条单测（`FileNameHelperTests` 9 + `FzLibDependencyTests` 5）。

阶段三复核后另修三处：`ApplicationInfo.ProgramDirectoryPath` 的尾随分隔符（日志与 GDAL 报错文案里 trim）、`LayerInfo.cs` 的 BOM 落空行、`Model.csproj` 的多余空行；文档计数按实测校正。

详见 [B4 计划](2026-12-B4-plan.md)、[B4 手测清单](checklists/B4.md)。





---

## 附：2026-12-03 安卓真机补测与 12-04 收尾

> 完整报告见 [2026-12-android-device-test-report.md](2026-12-android-device-test-report.md)。设备：小米平板 6 Pro（Android 15 / arm64，Wi-Fi 版，无 GPS provider）+ AVD `MapBoard_API36`。

- **D91（真机发现，已修）**：Wi-Fi 版平板没有 `gps` provider，`TrackServiceAndroidImpl.BeginListening` 硬编码 `LocationManager.GpsProvider`，点“开始记录”直接弹“轨迹记录失败 / provider "gps" does not exist”；`LocationDataSourceAndroidImpl` 同样先请求 GPS、异常后整个 try 中断，融合定位未请求，地图定位也失败。复核后调整修复：轨迹服务用 `GetProviders` + `IsProviderEnabled(fused)` 探针选提供者，定位总开关关闭时退回“存在就注册”；真机复测后改为同时向 GPS/融合/网络注册（小米平板的 fused 可注册但不回调）；定位数据源逐个直接请求 GPS/融合/网络并各自 try/catch，GNSS 注册失败时 GPS 点直接上屏；`MobileLocationProvidersTests` 9 条单测。
- **D92（真机发现，已修）**：打开“图层查询”后绑定汇总 `ours=1`——首行隐藏的逻辑运算符 Picker 双向绑定把 `SelectedItem=null` 写回非空枚举 `SqlLogicalOperator`。修复：`LogicalOperator` 改为可空，null 写回被 setter 忽略并主动通知绑定重推原值（不报绑定错，也不覆盖已选的“或”）；`QuerySqlBuilder` 对 null 按“且”处理，补 2 条单测。
- **D93（真机发现，已修）**：属性编辑清空数字框（如“状态”删空）后绑定汇总 `ours=1`——`Entry.Text` 双向绑定把 `""` 写回 `long?`/`double?`/`DateTime?` 失败。修复：`EmptyStringToNullConverter`（空串→null）用于三个 Entry。
- **轨迹启动失败路径（复核新增，已修）**：`TrackServiceAdapter` 同时监听 `Faulted` 快失败，不再白等 15 秒后弹误导性超时；`TrackViewModel` 启动期间跳过 Faulted 提示，避免同一次失败弹两个对话框。
- **诊断改进**：`BindingFailureCollector` 明细行补 `target=目标属性`，否则只看到 MAUI 未格式化的 `'{0}' cannot be converted to type '{1}'`。
- **图层面板视觉（12-04）**：行高 64dp→40dp（160px→100px @400dpi）、组头留白拉开、开关开态把手 `#14532D`（由 `SwitchHandler.Mapper` 按 `IsToggled` 设置，不依赖 VisualState）；深色主题开态轨道恢复为主色绿。
- **Release 与数据（12-04）**：同证书原地替换平板正式包 `com.autod.mapboard.maui`（`firstInstallTime` 保持 2023-10-10），旧包备份到 `C:\Running\android-test\installed-release.apk`；导入 `sample.mbmpkg`（27 图层）。当前正式包与 `publish` 均为 12-04 19:49/19:50 构建，不含把手最终修复，待重出。
- **修复后验证**：阶段四最终代码全量单测 854 通过、`verify.ps1` 10/10；模拟器诊断包启动/查询弹窗/清空数字框后 sleep 汇总均 `ours=0`；模拟器 GPS 路径轨迹记录通过（前台服务 `isForeground=true`、5 点 334 m、GPX 1918 B/10 trkpt）；Release 空底图 janky 2.65%、27 图层 33.7%。
- **未验/受限**：清单遗留 B10-C2/C7/C8/D4、B10.1-C3/B5/G5；“继续上次”续写；无 GPS 真机的 D91 复验；uibar 像素断言（模拟器无外网）；27 图层拖动性能；Release 最终包重出与替换。