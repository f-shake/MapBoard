# 安卓端遗留测试报告（2026-12-03 真机 + 模拟器，2026-12-04 收尾）

> 背景：平板上线前，按 `docs/refactor/checklists/` 里 B2/B10/B10.1/B10.2/B11/B11.1 遗留的安卓待验项做补测，并按用户要求收口图层面板视觉、用 Release 包替换平板正式包。
> 设备：小米平板 6 Pro（`23046RP50C`，Android 15 / SDK 35 / arm64-v8a / 2880×1800 / 400dpi，无线 adb）；中途平板被取走后改用 AVD `MapBoard_API36`（API 36 / x86_64 / 1080×2400 / 420dpi）。
> 结论：**主表 30 项中实际执行约 23 项，发现并修复 3 个真机可达缺陷（D91~D93）**；另有 7 项清单遗留未验、1 个疑似问题（轨迹“继续上次”续写）、1 项环境受限（uibar 像素断言）。12-04 完成图层面板视觉收口，并用 Release 包替换平板正式包、导入 27 图层数据。

---

## 1. 设备与构建

| 项 | 事实 |
|---|---|
| 真机 | Android 15 / SDK 35 / arm64-v8a；无 GPS provider（`dumpsys location` 只有 passive/network/fused，Wi-Fi 版平板） |
| 模拟器 | AVD `MapBoard_API36`，API 36 / x86_64 / 1080×2400；有 `gps` provider，可用 `adb emu geo fix` 打点；**无外网**（ESRI 在线底图全部是 “Map data not yet available” 占位图） |
| 诊断包 | `dotnet build MapBoard.MAUI -f net10.0-android -c Debug -r android-arm64 -p:AndroidFastDeploymentType=None -p:EmbedAssembliesIntoApk=true -p:EnableDiagnostics=true`（模拟器把 `-r` 换成 `android-x64`） |
| Release 包 | `dotnet publish MapBoard.MAUI -f net10.0-android -r android-arm64 -c Release -p:AndroidKeyStore=true` → `MapBoard.MAUI/bin/Release/net10.0-android/android-arm64/publish/com.autod.mapboard.maui-Signed.apk`（93.4 MB，versionName `2026.12.5` / versionCode `20261205`） |
| 平板正式包 | 2026-12-04 19:50 用上述 Release 包**原地替换**了 `com.autod.mapboard.maui`（同证书 SHA-256 `22836480…`，`firstInstallTime` 保持 2023-10-10，数据目录保留）；旧版 APK 已备份到 `C:\Running\android-test\installed-release.apk` |
| 正式包数据 | 已通过应用内“加载外部地图包”导入 `sample.mbmpkg`（2026-11-29，27 图层）；导入前该正式包项目为空（“暂无图层”） |

> 注意：平板正式包与 `publish` 目录里的 Release APK 都是 **12-04 19:49/19:50 构建**，不含之后“开关把手初始颜色”的最终修复；Debug 包已更新到最终代码。Release 最终包待用户确认观感后重出并再次替换。

---

## 2. 测试项与结果

### 2.1 通过（真机实测，截图/日志见 `C:\Running\android-test\shots`）

| 项 | 证据 |
|---|---|
| 安装/升级 debug 包（保留数据） | `adb install -r` 成功；`dumpsys package` versionName=2026.12.5 / versionCode=20261205 |
| Release 替换正式包（保留数据） | 签名校验一致；`firstInstallTime` 仍为 2023-10-10；升级后正常启动 |
| 导入地图包到正式包 | 文件选择器选中 `sample.mbmpkg`，导入后图层面板出现 27 个图层 |
| 冷启动与绑定启动汇总 | logcat `BINDING_SCOPE attached diagnostics=on`、`startup ours=0 external=0 unknown=0` |
| 主菜单（B10-C1/C4） | 菜单锚定在菜单按钮上方；测量长度/测量面积/设置/退出四项动作均可达 |
| 测量（B2-40/B10-C4） | 测量长度两点 9908.72 km、取消返回正常 |
| 设置弹窗（B10.1-D1/D2/D3、B11-B5） | 原生对话框、分组/开关/数值项；改开关后“取消”不保存、重进仍是原值；改最短记录距离 5 → 应用 → 重进为 5 → 还原 2；输入 `abc` 被拒并显示“请输入不小于 0 的整数”，对话框不关；`99999` 可保存 |
| 地图包导入（B10.1-D8） | 98 MB 真机包导入出现原生“正在导入地图”进度框；点框外/返回键均不可取消；完成后 27 个图层出现在图层面板，`layers.json` 同步 |
| 图层面板（B10-D2、B10.1-E1/E2/E4） | 按层序/按分组切换正常；分组列表组头与行同容器滚动；点组头“全部隐藏/全部可见”整组切换正确 |
| 图层面板视觉收口（12-04） | 行高 64dp→40dp（160px→100px @400dpi）；组头与上方内容拉开；开态把手深绿 `#14532D`、关态深灰，初始加载即为开态颜色 |
| 图层样式（B10.1-D5） | 透明度拖到 40% → 取消 → `layers.json` 仍为 1；再改 40% → 应用 → 0.3916；还原 100% 成功 |
| 属性表（B10.1-D6、D83） | 表头/行 x 对齐；分页 1/1、每页 50；窄屏需横向滚动才能看到“选择”列，滚动正常（D83 生效） |
| 属性查看/编辑（B10.1-D7） | “属性”只读对话框只有关闭；“编辑”进入编辑模式后“编辑属性”对话框有取消/应用；把状态 0→2 后应用，重开读回 2；恢复 0 |
| 图层查询（B10-D5/B10.1-D4） | 条件增删、字段/运算符原生选择器正常；成功时“查询结果：共 5 个要素”并可查看结果（地图缩放并选中）；空结果提示“没有查询到任何要素”；非法字段 SQL 显示“查询失败：SQLite error…”且对话框不关 |
| 图层删除 | 转换出的轨迹图层（20260601-082817）经“图层选项→删除→是”移除，列表消失 |
| 轨迹列表（B10-D3、B10.1-F3/F5） | 列表名称/时间/时长/距离；刷新正常；文件被移走后删除该行不崩溃、列表已刷新 |
| 轨迹加载/转图层（B2-42） | 行菜单“加载→作为临时轨迹打开”地图缩放显示；“转换为图层”生成同名图层并出现在图层列表 |
| 文件管理/FTP（B2-44） | 打开FTP/关闭FTP 连续 3 个循环正常，无“关闭后再开报错”；PC 侧 `Test-NetConnection 192.168.0.7:2222` 成功；目录单选与“保存轨迹到下载目录”入口正常 |
| 底图面板（B10.1-H3） | 打开正常；“清除缓存”确认框→“缓存已清空”；五个下划线链接触区高度均 110px（400dpi 下 = 44dp） |
| 深浅主题 | `cmd uimode night yes/no` 切换后应用不崩溃、地图仍全屏；状态栏区域像素分析 std 21~56（不是静态色带，地图在其后） |
| 旋转（B10.1-B5 部分） | 竖屏 root `[0,0][1800,2880]`、横屏 `[0,0][2880,1800]`；侧栏顶部仍只留一次系统栏高度（标题 y=90），底栏位置正确 |
| 稳定性（B10.1-G1/G2） | 地图页连按 6 次返回 + Home 再回来不崩溃；退出（菜单→退出）后 `pidof` 为空，重开新 pid 正常 |
| 分享（B10-C4 的轨迹入口） | 原生分享面板出现，分享对象为 `20261203-221911.gpx`（Quick Share/Gmail/Drive） |

### 2.2 发现并修复的问题

| 编号 | 现象（真机实测） | 根因 | 修复 |
|---|---|---|---|
| **D91** | 平板点“开始记录”立即弹“轨迹记录失败 / provider "gps" does not exist”；地图“定位”同样拿不到位置 | `TrackServiceAndroidImpl.BeginListening` 硬编码 `LocationManager.GpsProvider`；`LocationDataSourceAndroidImpl` 先请求 GPS、抛异常后整个 `try` 中断，融合定位的请求被跳过。Wi-Fi 版平板没有 GPS provider | 轨迹服务：先按 `GetProviders` + fused 探针选首选提供者（定位关闭时退回“存在”），再同时向 GPS/融合/网络注册（小米平板的 fused 可注册但不回调，至少一个成功即可）；定位数据源：逐个直接请求 GPS/融合/网络并各自 try/catch，不再因“enabled 为空”整段失败；GNSS 注册失败时 GPS 点直接上屏；新增 9 条提供者单测 |
| **D92** | 走完“图层查询”后绑定汇总 `ours=1`（B10-E2 要求核心流程后为 0） | 查询条件首行的逻辑运算符 Picker 隐藏，但双向绑定初始化/复位时 `SelectedItem=null` 被写回非空枚举 `SqlLogicalOperator`，MAUI 转换失败 | 把 `SqlWhereClauseItem.LogicalOperator` 改为可空（`SqlLogicalOperator?`）：null 写回被 setter 忽略并主动通知绑定重新推回原值，既消除绑定错误、也不会把用户选的“或”静默改成“且”；`QuerySqlBuilder` 对 null 按“且”处理，补 2 条单测（复核发现 `Binding.DoNothing` 在单值绑定不生效，原转换器方案已删除） |
| **D93** | 属性编辑时清空数字框（如把“状态”删空）后绑定汇总 `ours=1`（表为 `AttributeListView.xaml`） | `Entry.Text` 双向绑定把 `""` 写回 `long?`/`double?`/`DateTime?`，转换失败 | 新增 `EmptyStringToNullConverter`（空串→null），用于 `IntValue`/`FloatValue`/`DateTimeValue` 三个 Entry |

> 诊断配套：`BindingFailureCollector` 的明细行补充了 `target=目标属性`。没有它，两条失败只显示 MAUI 未格式化的 `'{0}' cannot be converted to type '{1}'`，无法定位到 Picker.SelectedItem。

> 验证过程中另修了一处工具问题：`scripts/verify.ps1` 用 `Get-Content -Raw` 读 `verify-baseline.json`，在 Windows PowerShell 5.1 下按 GBK 解码无 BOM 的 UTF-8 基线会抛 `ConvertFrom-Json : Invalid object passed in`（文件是 PowerShell 7 的 `Set-Content -Encoding utf8` 写的，无 BOM）。改为显式 `-Encoding UTF8` 读取，5.1 与 7 都能通过。

### 2.3 修复验证（模拟器 / 真机）

| 项 | 结果 |
|---|---|
| 新增单测 | `MobileLocationProvidersTests` 9 条通过（含无 GPS、GPS 被禁用、`enabled` 为空回退、全无可用源），全量 `dotnet test` **849 通过 / 0 失败 / 0 跳过**（扩充单测前） |
| 构建验收 | `scripts/verify.ps1 -SkipGitCheck -IncludeAndroid`：**10/10 通过**，警告均在基线内（MAUI 148 上限内） |
| 绑定回归 | 修复后重装诊断包：启动 `ours=0`；打开查询弹窗后 sleep 汇总 `ours=0`；属性编辑清空数字框后 sleep 汇总 `ours=0`（修复前分别为 1）；复核改为可空 `LogicalOperator` 方案后，平板打开查询弹窗再 sleep，汇总仍为 `ours=0` |
| 轨迹记录（GPS 路径） | 模拟器 `geo fix` 打 6 点后开始记录：浮条“正在记录轨迹”、面板实时显示 5 点/334 m/精度 5.0 m/卫星 0/6；`dumpsys` 确认 `AndroidTrackService isForeground=true`；停止后生成 `files/Track/20261203-221911.gpx`（1918 B、10 个 trkpt），列表出现“20261203轨迹” |
| 继续上次 | 点“继续上次”能启动记录、浮条出现；**但随后停止后，目标 GPX 文件大小未变、列表距离仍 334 m**，未能证明“距离连续”。列为待专项（未登记为缺陷，需在有网/有 GPS 环境复现一次） |
| Release 帧率（12-04） | 空底图：680 帧、janky 2.65%、50th/90th/95th/99th = 8/10/11/18 ms；导入 27 图层后：252 帧、janky **33.7%**、90th/95th/99th = 42/61/150 ms（剩余卡顿来自图层/标注渲染，不是调试模式） |

### 2.4 未覆盖 / 受限

| 项 | 原因 |
|---|---|
| uibar 像素断言（`verify-android-uibar.ps1`） | 模拟器无外网，ESRI 底图全是占位图，平移后像素不变，脚本判失败（0.0%）。截图确认无静态色带；属环境限制，B10.2 时同脚本通过 |
| 清单遗留 7 项 | B10-C2/C7/C8/D4、B10.1-C3/B5/G5：列表行菜单锚定口径、菜单限高、弹窗内再开菜单、保存失败注入、“缩放到图层”入口、分屏、崩溃节流；均未执行（详见四份清单追加段） |
| D91 的“无 GPS 真机”最终验证 | 平板切回 Debug 后未再跑“开始记录/定位”；兜底逻辑已由 9 条单测覆盖，模拟器上 GPS 路径通过。平板可用时补一次 |
| 真机挖孔观感、真实 GPS/卫星/指南针、性能 | 无对应硬件/条件（平板无挖孔；室内无卫星） |
| 触控目标 | 图层面板行高 40dp、开关 36dp，低于 Android 建议的 48dp；这是用户明确要求“更小一点”的取舍，误触到整行会打开图层菜单（删除有二次确认） |
| Release 最终包 | `publish` 与平板正式包均为 12-04 19:49/19:50 构建，不含把手初始颜色最终修复；待确认后重出并替换 |

---

## 3. 交付物与证据

- Release 包：`MapBoard.MAUI/bin/Release/net10.0-android/android-arm64/publish/com.autod.mapboard.maui-Signed.apk`（arm64，**93.4 MB**，2026.12.5 / 20261205；为 12-04 19:49 构建，待最终重出）。
- 旧版正式包备份：`C:\Running\android-test\installed-release.apk`（版本 1.0 / versionCode 1，可回滚，未验证回滚安装）。
- 诊断包：`MapBoard.MAUI/bin/Debug/net10.0-android/android-arm64/com.autod.mapboard.maui.debug-Signed.apk`、`...\android-x64\...`。
- 截图：`C:\Running\android-test\shots\`（01~89 真机，90~104 模拟器，12-04 的 `release-*`/`debug-*` 为正式包与 Debug 包验证）。
- 日志：`C:\Running\android-test\build-*.log`、`layers*.json`、`verify-final.log`；设备日志在 `files/Logs/binding-errors.log`（debug 包，`run-as` 可读）。
- 盘点输入：`C:\Running\android-test\inventory\01-checklists.md`、`02-defects.md`、`03-automation.md`。

---

## 4. 结论

1. 安卓端功能面在真机上整体可用：启动、地图、图层、样式、属性表/属性编辑、查询、导入导出入口、轨迹列表/加载/转图层、FTP、缓存、主题、旋转、退出都通过；12-04 图层面板视觉收口已在真机确认。
2. 三个缺陷都在真机可达路径上，且两个是 `ours=0` 绑定守卫的回归——B11 阶段的模拟器验收没覆盖“无 GPS 平板”和“清空数字框/打开查询弹窗”这两条路径，本次补上并修复。
3. 平板正式包已用同证书 Release 替换并导入 27 图层数据，旧版 APK 已备份；剩余事项：① 平板可用时补 D91 真机复验；② 有网环境跑一次 `verify-android-uibar.ps1`；③ 确认把手观感后重出最终 Release 并再次替换；④ 如需要，再排查 27 图层工程的拖动性能。
---

## 5. 阶段四验证记录（2026-12-04 最终代码）

| 项 | 结果 |
|---|---|
| 全量单测（单线程） | **854 通过 / 0 失败 / 0 跳过** |
| 构建验收 | `scripts/verify.ps1 -SkipGitCheck -IncludeAndroid` **10/10 通过**（警告不超基线） |
| 启动/绑定 | 平板诊断包 `startup ours=0`；打开查询弹窗并切后台后 `sleep ours=0` |
| 图层面板 | 行高 100px；开态把手 `#14532D`（手动切换与重启后的初始加载均生效）；行距/组序正常 |
| 轨迹记录 | 开始记录成功（修复前立即失败）；同时向 GPS/融合/网络注册；35s 内收到 1 次网络定位；静止时不足 4 个点，未生成 GPX（`SaveGpx` 要求 ≥4 点，非失败） |
| 地图定位 | 点击定位无错误提示；`dumpsys location` 有本应用的定位请求与回调记录 |
| uibar 像素断言（平板） | 状态栏通过（平移后变化 100%）；导航条断言不通过（底栏与导航条区域中位色差 90–119，平板横屏下底栏未铺到导航条），待确认是否接受该布局差异 |
| 阶段四发现并修复 | ① `MobileGuardTests` 因 `Styles.xaml` 的 `DataTrigger` 失败 → 把手改由 `SwitchHandler.Mapper` 按 `IsToggled` 设置；② 真机轨迹只注册首选 provider（fused）收不到回调 → 改为同时注册 GPS/融合/网络 |
