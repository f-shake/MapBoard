using FlaUI.Core.AutomationElements;
using FlaUI.Core.Capturing;
using FlaUI.Core.Definitions;
using FlaUI.Core.Input;
using FlaUI.Core.WindowsAPI;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using System.Text.Json;
using System.Threading;
using Xunit;

namespace MapBoard.UiTests.Smoke;

/// <summary>
/// 冒烟五步（计划 §2.11 / Q7-C）：启动 → 加载工程 → 地图交互 → 编辑 → 重开。
///
/// 证据口径（诚实边界）：
/// - 硬证据：种子里的第一个图层名出现在主窗口 UIA 文本；保存后 layers.geodatabase 的修改时间与 SHA256 都变化；
///   重开后图层名仍出现、数据库哈希保持保存后的值；
/// - 弱证据：主窗口截图（地图是 ArcGIS 原生渲染，UIA 只能看到容器，渲染正确性靠人看图判断）；
/// - **未证明**：要素级（新画的点是否还在）需要读属性表，本用例不覆盖，报告里不得写成“要素已保存”。
/// 截图目录由 MAPBOARD_UITEST_SHOTS 指定，脚本会校验有产物。
/// </summary>
public class SmokeWorkflowTests
{
    private const string ShotDirectoryVariable = "MAPBOARD_UITEST_SHOTS";

    [Fact]
    public void FiveStepSmoke_LoadInteractEditPersist()
    {
        // 与其它 UI 用例串行共用一个副本：前面的数据损坏用例会把 layers.json 隔离掉，
        // 冒烟必须从干净的种子数据开始，否则会误判“工程没加载出来”。
        TestData.ResetFromSeed();

        string shots = GetShotDirectory();
        Directory.CreateDirectory(shots);
        foreach (string old in Directory.GetFiles(shots, "*.png"))
        {
            File.Delete(old);
        }

        string databasePath = Path.Combine(TestEnvironment.AppDirectory, "Data", "layers.geodatabase");
        DateTime databaseWriteTimeBefore = ReadWriteTimeUtc(databasePath);
        string databaseHashBefore = ReadFileHash(databasePath);

        int layerNodesBefore;
        string firstLayerName;

        // 步骤 1：启动 + 步骤 2：加载工程
        using (AppSession session = AppSession.Start())
        {
            session.DismissDialogs();
            Assert.False(session.HasOpenDialog(), "启动期提示框没有关闭干净");

            SaveShot(shots, "01-startup", session.MainWindow);

            // “工程加载出来了”的硬证据：种子数据里的第一个图层名必须出现在主窗口 UIA 文本里。
            // 单看 TreeItem 数量不可靠（iNKORE（原 ModernWpf）的树可能把节点暴露成 ListItem，其它列表也会混进来）。
            firstLayerName = ReadFirstLayerName();
            string windowText = session.GetMainWindowText();
            Assert.Contains(firstLayerName, windowText);

            layerNodesBefore = CountLayerTreeNodes(session);

            // 步骤 3：地图交互（滚轮缩放 + 拖拽平移），截图内容应发生变化
            var bounds = session.MainWindow.BoundingRectangle;
            var mapCenter = new System.Drawing.Point(
                (int)(bounds.Left + bounds.Width * 0.5),
                (int)(bounds.Top + bounds.Height * 0.7));

            string beforeShot = SaveShot(shots, "02-map-before", session.MainWindow);
            Mouse.MoveTo(mapCenter);
            Mouse.Scroll(3);
            Thread.Sleep(700);
            Mouse.Drag(mapCenter, new System.Drawing.Point(mapCenter.X - 80, mapCenter.Y - 50), MouseButton.Left);
            Thread.Sleep(700);
            string afterShot = SaveShot(shots, "03-map-after-interaction", session.MainWindow);
            Assert.NotEqual(ReadFileHash(beforeShot), ReadFileHash(afterShot));

            // 步骤 4：编辑（进入绘制态 → 画一个点 → 结束 → 关窗保存）
            EnterPointDrawing(session);
            Mouse.LeftClick(mapCenter);
            Thread.Sleep(800);
            Keyboard.Press(VirtualKeyShort.ENTER);
            Thread.Sleep(500);
            SaveShot(shots, "04-edit-point", session.MainWindow);

            session.Close();
        }

        Assert.True(File.Exists(databasePath), "保存后找不到 layers.geodatabase");
        DateTime databaseWriteTimeAfter = ReadWriteTimeUtc(databasePath);
        string databaseHashAfter = ReadFileHash(databasePath);
        Assert.True(
            databaseWriteTimeAfter > databaseWriteTimeBefore,
            $"绘制后保存没有写入数据库：前后修改时间都是 {databaseWriteTimeBefore:O}");
        Assert.NotEqual(databaseHashBefore, databaseHashAfter);

        // 步骤 5：重开。硬证据=工程能正常打开（图层树非空）+ 数据库内容仍是保存后的那一份；
        // 要素级（“新画的点还在”）要读属性表，当前未自动化，已在计划 §2.11 登记为未证明。
        using (AppSession session = AppSession.Start())
        {
            session.DismissDialogs();
            SaveShot(shots, "05-reopen", session.MainWindow);
            Assert.Contains(firstLayerName, session.GetMainWindowText());
            int layerNodesAfter = CountLayerTreeNodes(session);
            Assert.Equal(layerNodesBefore, layerNodesAfter);
            Assert.Equal(databaseHashAfter, ReadFileHash(databasePath));
            session.Close();
            Assert.Equal(0, session.ExitCode);
        }
    }

    private static void EnterPointDrawing(AppSession session)
    {
        // “绘制”在主工具栏上不一定暴露名字（SplitButton 的 UIA 名字可能为空），
        // 但“点”这个绘制工具按钮是常驻可见的，所以优先直接用它。
        AutomationElement drawElement = FindByName(session.MainWindow, "绘制");
        if (drawElement != null)
        {
            Activate(drawElement);
            Thread.Sleep(600);
        }

        AutomationElement pointElement = FindByName(session.MainWindow, "点")
            ?? FindByName(session.MainWindow, "多点");
        Assert.True(
            pointElement != null,
            "找不到“点”绘制工具。候选元素：" + DumpCandidates(session.MainWindow));
        Activate(pointElement);
        Thread.Sleep(600);
    }

    /// <summary>
    /// 诊断用：把名称里含绘制相关字样的元素及其控件类型列出来，失败时贴进断言消息。
    /// </summary>
    private static string DumpCandidates(Window window)
    {
        try
        {
            var lines = window
                .FindAllDescendants()
                .Where(e => !string.IsNullOrWhiteSpace(e.Name))
                .Select(e =>
                {
                    string name = e.Name.Trim();
                    var type = e.ControlType;
                    var rect = e.BoundingRectangle;
                    return new { name, type, rect };
                })
                .Where(x => x.name.Contains('绘') || x.name.Contains('点') || x.name.Contains('线') || x.name.Contains('面'))
                .Take(30)
                .Select(x => $"[{x.type}] {x.name} ({x.rect.Left},{x.rect.Top},{x.rect.Width}x{x.rect.Height})");

            return string.Join(" | ", lines);
        }
        catch (Exception ex)
        {
            return "诊断失败：" + ex.Message;
        }
    }

    private static int CountLayerTreeNodes(AppSession session)
    {
        try
        {
            AutomationElement[] treeItems = session.MainWindow
                .FindAllDescendants(cf => cf.ByControlType(ControlType.TreeItem));
            if (treeItems.Length > 0)
            {
                return treeItems.Length;
            }

            // iNKORE（原 ModernWpf）的树可能把节点暴露成 ListItem；这里只做“重开前后数量一致”的辅助比对，
            // “工程加载出来了”由上层的图层名断言负责，不依赖这个数字。
            return session.MainWindow
                .FindAllDescendants(cf => cf.ByControlType(ControlType.ListItem))
                .Length;
        }
        catch (Exception)
        {
            return 0;
        }
    }

    /// <summary>
    /// 从种子数据里读第一个图层名，用来断言“主窗口里真的出现了这个工程”。
    /// </summary>
    private static string ReadFirstLayerName()
    {
        string layersJson = Path.Combine(TestData.SeedDirectory, "Data", "layers.json");
        using JsonDocument document = JsonDocument.Parse(File.ReadAllText(layersJson));
        JsonElement layers = document.RootElement.GetProperty("Layers");
        return layers[0].GetProperty("Name").GetString();
    }

    /// <summary>
    /// 按名称找工具栏元素。iNKORE 的 SplitButton 在 UIA 里不一定是 Button 控件类型，
    /// 所以不限类型，只按名字匹配，并且优先选体积正常、可见且靠上的那个（工具栏在最上面）。
    /// </summary>
    private static AutomationElement FindByName(Window window, string name)
    {
        AutomationElement[] candidates = window.FindAllDescendants(
            cf => cf.ByName(name));

        return candidates
            .Where(c => c.BoundingRectangle.Width > 0 && c.BoundingRectangle.Height > 0)
            .OrderByDescending(c => c.ControlType == ControlType.SplitButton || c.ControlType == ControlType.Button || c.ControlType == ControlType.MenuItem ? 1 : 0)
            .ThenByDescending(c => c.BoundingRectangle.Width * c.BoundingRectangle.Height)
            .ThenBy(c => c.BoundingRectangle.Top)
            .FirstOrDefault();
    }

    /// <summary>
    /// 工具栏按钮有普通按钮和 ToggleButton 两种，Invoke 不可用时依次试 Toggle 和鼠标点击。
    /// </summary>
    private static void Activate(AutomationElement element)
    {
        try
        {
            element.AsButton().Invoke();
            return;
        }
        catch (Exception)
        {
        }

        try
        {
            var toggle = element.Patterns.Toggle.PatternOrDefault;
            if (toggle != null)
            {
                toggle.Toggle();
                return;
            }
        }
        catch (Exception)
        {
        }

        element.AsButton().Click();
    }

    /// <summary>
    /// 截主窗口（而不是整屏）：整屏截图会把时钟、鼠标、别的窗口一起拍进去，
    /// 前后比对像素就只能证明“屏幕变了”，不能归因到地图。
    /// </summary>
    private static string SaveShot(string directory, string name, Window window)
    {
        string path = Path.Combine(directory, name + ".png");
        using CaptureImage image = Capture.Element(window, null);
        image.ToFile(path);
        return path;
    }

    private static string GetShotDirectory()
    {
        string configured = Environment.GetEnvironmentVariable(ShotDirectoryVariable);
        if (!string.IsNullOrWhiteSpace(configured))
        {
            return configured;
        }

        return Path.Combine(Path.GetDirectoryName(TestEnvironment.AppDirectory.TrimEnd('\\')) ?? ".", "smoke-shots");
    }

    private static DateTime ReadWriteTimeUtc(string path)
    {
        return File.Exists(path) ? File.GetLastWriteTimeUtc(path) : DateTime.MinValue;
    }

    private static string ReadFileHash(string path)
    {
        if (!File.Exists(path))
        {
            return string.Empty;
        }

        // 地理数据库在程序运行期间被 ArcGIS 打开并持有句柄：用 FileShare.ReadWrite 且带重试，
        // 否则拿哈希会撞上“文件被另一进程占用”。
        for (int attempt = 1; attempt <= 20; attempt++)
        {
            try
            {
                using FileStream stream = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
                return Convert.ToHexString(SHA256.HashData(stream));
            }
            catch (IOException) when (attempt < 20)
            {
                Thread.Sleep(250);
            }
        }

        throw new IOException($"无法读取文件哈希（持续被占用）：{path}");
    }
}
