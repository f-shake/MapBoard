# MapBoard.Wpf

从 [FzLib](https://github.com/f-shake/FzLib) 内化出来的 WPF 界面层，B5 批次引入。

## 来源

- 仓库：`github.com/f-shake/FzLib`
- 提交：**`224cc5b`**（`FzCoreLib.Windows/` 与 `ModernWpf.FzExtension/` 两个工程）
- 选这个提交的原因：与本项目原先引用的 `libs/FzCoreLib.Windows.dll`、`libs/ModernWpf.FzExtension.dll` 行为一致（`master` tip 在这之后只做过异常捕捉重构）。

## 只搬了"实际被引用"的部分

搬入前用元数据 + BAML 双证列过清单（见 `docs/refactor/2026-12-B5-plan.md` §0.4）：编译产物直接引用的类型 28 个、传递依赖 12 个。**没有搬**的有：`FzLib.Device`（热键/键鼠钩子，连带 ControlzEx 依赖）、`TrayIcon`、`Startup`、`ConfigurationHelper`、`IO/*`、`WindowBase`/`UserControlBase`/`DialogWindowBase`（我们自己的同名基类在 `MapBoard.UI.UI` 里）、`PanelExport`，以及 `Properties/*.Designer.cs`。

## 与原实现的偏差

搬动时只改命名空间（`FzLib.WPF.*` → `MapBoard.Wpf.*`）与 UI 库（ModernWpf → iNKORE），另有以下**有意偏离**，其余逐文件对照源码未改：

1. **`Program/SingleInstance.cs` 是重写的**，不搬原 195 行实现：只保留互斥量语义（`Local\` 作用域命名互斥量），因为原实现的 `CheckAndOpenWindow<T>` 在本项目里早已注释掉，而它内部依赖 `FzStandardLib` 的 `SimplePipe`。
2. **`Program/FileFormatAssociationUtility.cs`** 的程序路径改用 `FzLib.Application.ApplicationInfo.ProgramFilePath`（原为 `FzLib.Program.App.ProgramFilePath`）；单文件发布下 `Assembly.Location` 是空串，不能用它。
3. **`Controls/SmoothScrollViewerHelper.cs`** 里"每次滚动行数"由 `System.Windows.Forms.SystemInformation.MouseWheelScrollLines` 改为同一数据源 `SPI_GETWHEELSCROLLLINES`，避免为一行代码把 WinForms 拖进 WPF 库；同时删掉了一个从未使用的私有字段。
4. **`Converters/FileLength2StringConverter.cs`** 原来调 `FzStandardLib.NumberConverter.ByteToFitString`，改为就地复刻（负数 → 空串、1024 进制、两位小数）。
5. **`CommonDialog/CommonDialog.cs`** 的 `ShowAsync` 加了 `try/finally` 清 `CurrentDialog`（B5 的 D62 修复）：原实现在 `base.ShowAsync()` 抛异常时会把串行队列永久卡住。
6. **UI 库相关**：`ContentDialog` 等基类换 iNKORE；`Theme` 的 `ThemeManager`/`ElementTheme` 换 iNKORE 命名空间；XAML 里 `ui:` 前缀走 `http://schemas.inkore.net/lib/ui/wpf/modern`，`SimpleStackPanel` 走 `iNKORE.UI.WPF` 的 `http://schemas.inkore.net/lib/ui/wpf`（`ikw:` 前缀）。

## 约定

- 本工程只依赖 WPF + iNKORE + FzLib，**不引用 `MapBoard.*` 业务工程**。
- 改这里等于改所有对话框/蛇条/滚动/主题的外观与行为，改完跑 `scripts\verify-ui.ps1` 与 `scripts\verify-smoke.ps1`。
- 原工程是 Apache-2.0；本目录文件保留原有文件头。
