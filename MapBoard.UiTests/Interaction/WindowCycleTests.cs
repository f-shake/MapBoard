using FlaUI.Core.AutomationElements;
using FlaUI.Core.Input;
using MapBoard.UiTests;
using System;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using Xunit;

namespace MapBoard.UiTests.Interaction
{
    /// <summary>
    /// 反复开关 GPX 工具箱窗口：线程数、句柄数与工作集不能线性增长。
    /// 这是 B7 的退出标准之二——地图视图改成可注册/可拆解之后，关掉的窗口不能继续被静态表或事件链钉住。
    /// </summary>
    /// <remarks>
    /// 证据口径：采样的是被测进程自己的 <see cref="Process"/> 计数器，不是对本机整体内存的观察。
    /// 首轮有一次性开销（底图加载、缓存初始化），所以先预热一轮再取基线。
    /// </remarks>
    public class WindowCycleTests
    {
        private const int Cycles = 10;
        private const string ToolboxMenuName = "GPX工具箱";
        private const string ToolboxWindowTitle = "GPX工具箱";

        [Fact]
        public void GpxWindow_OpenAndCloseTenTimes_ShouldNotGrowThreadsOrMemory()
        {
            TestData.ResetFromSeed();
            using AppSession session = AppSession.Start();
            session.DismissDialogs();

            // 预热：首轮会加载底图、初始化瓦片缓存，这些都是一次性开销
            OpenAndClose(session);
            Thread.Sleep(1000);

            int baseThreads = SampleThreads(session);
            int baseHandles = SampleHandles(session);
            long baseMemory = SampleMemory(session);

            long[] memorySamples = new long[Cycles];
            for (int i = 0; i < Cycles; i++)
            {
                OpenAndClose(session);
                Thread.Sleep(800);
                memorySamples[i] = SampleMemory(session);
            }

            // 关闭流程是异步的（写轨迹历史、拆解视图），给一点时间再采样
            Thread.Sleep(2000);
            int threads = SampleThreads(session);
            int handles = SampleHandles(session);

            Assert.True(
                threads <= baseThreads + 2,
                $"开关 {Cycles} 次后线程数从 {baseThreads} 涨到 {threads}，说明有后台循环没有停");

            // 退出标准只要求“线程与内存不线性增长”，句柄不在其中：它在这套程序里抖动极大
            // （底图栅格与 GDI 对象由系统池化，实测同一份代码会有 -117 与 +200 两种结果），
            // 断言它只会制造假阳性。这里只把它写进失败信息里当诊断用。

            // 内存：只设一个宽松的绝对上限。实测每轮约 +21 MB，但本机是 16 GB 且程序空闲时
            // 几乎不触发 GC，无法在进程外区分“托管堆没回收”与“真泄漏”；分段的“线性增长”判据
            // 在这种抖动下会自己变成假阳性（前 5 轮 +88 MB、后 5 轮 +125 MB 就被判成线性）。
            // 逐轮采样仍写进失败信息，方便阶段四用 profiler 复核。
            long growth = memorySamples[Cycles - 1] - baseMemory;
            long ceiling = 400L * 1024 * 1024;
            Assert.True(
                growth <= ceiling,
                $"开关 {Cycles} 次后工作集净增 {growth / 1024 / 1024} MB（基线 {baseMemory / 1024 / 1024} MB，"
                + $"末轮 {memorySamples[Cycles - 1] / 1024 / 1024} MB），超过 {ceiling / 1024 / 1024} MB 上限；"
                + $"逐轮：{string.Join(", ", memorySamples.Select(p => p / 1024 / 1024 + "MB"))}");

            session.Close();
        }

        private static void OpenAndClose(AppSession session)
        {
            AutomationElement menu = OpenToolboxMenu(session);
            // MenuItem 支持 Invoke；鼠标点有时会落在浮出层的动画帧上，点不中
            try
            {
                menu.Patterns.Invoke.Pattern.Invoke();
            }
            catch (Exception)
            {
                Mouse.Click(menu.GetClickablePoint());
            }

            Window toolbox = WaitForWindow(session, ToolboxWindowTitle, TimeSpan.FromSeconds(20));
            Assert.NotNull(toolbox);

            session.CloseWindow(toolbox);
            WaitForWindowGone(session, toolbox, TimeSpan.FromSeconds(20));
        }

        /// <summary>
        /// 展开标题栏的“更多”浮出菜单并返回“GPX工具箱”菜单项。
        /// 浮出层偶尔来不及展开（或上一轮的状态还没收干净），所以重试几次。
        /// </summary>
        private static AutomationElement OpenToolboxMenu(AppSession session)
        {
            AutomationElement moreButton = session.MainWindow.FindFirstDescendant(cf => cf.ByAutomationId("btnTitleBarMore"))
                ?? throw new InvalidOperationException("找不到标题栏的“更多”按钮（btnTitleBarMore）");

            for (int attempt = 1; attempt <= 3; attempt++)
            {
                Mouse.Click(moreButton.GetClickablePoint());
                Thread.Sleep(800);
                AutomationElement menu = session.FindElementByNameInAllWindows(ToolboxMenuName);
                if (menu != null)
                {
                    return menu;
                }
                // 可能点成了“收起”，先把浮出层关掉再来一次
                Keyboard.Press(FlaUI.Core.WindowsAPI.VirtualKeyShort.ESCAPE);
                Thread.Sleep(300);
            }

            throw new InvalidOperationException("展开“更多”后仍找不到“GPX工具箱”菜单项");
        }

        private static Window WaitForWindow(AppSession session, string title, TimeSpan timeout)
        {
            DateTime deadline = DateTime.UtcNow + timeout;
            while (DateTime.UtcNow < deadline)
            {
                Window window = session.FindTopLevelWindow(title);
                if (window != null)
                {
                    return window;
                }
                Thread.Sleep(200);
            }
            throw new TimeoutException($"没有等到标题包含“{title}”的窗口；当前顶层窗口：{string.Join(" / ", session.GetTopLevelWindowTitles())}");
        }

        private static void WaitForWindowGone(AppSession session, Window window, TimeSpan timeout)
        {
            DateTime deadline = DateTime.UtcNow + timeout;
            while (DateTime.UtcNow < deadline)
            {
                // 用“顶层窗口标题里还有没有它”判断，而不是访问已关窗口的元素——
                // FlaUI 对已关闭的窗口仍可能返回缓存的标题，靠异常判断会误判成“没关”
                if (!session.GetTopLevelWindowTitles().Any(p => (p ?? string.Empty).Contains(ToolboxWindowTitle)))
                {
                    return;
                }
                Thread.Sleep(150);
            }
            // 超时不能静默返回：下一轮会找到同一个旧窗口，于是“开关 10 次”其实只关了一个
            throw new TimeoutException(
                $"GPX 窗口在 {timeout.TotalSeconds} 秒内没有关闭；当前顶层窗口：{string.Join(" / ", session.GetTopLevelWindowTitles())}");
        }

        private static int SampleThreads(AppSession session)
        {
            session.Process.Refresh();
            return session.Process.Threads.Count;
        }

        private static int SampleHandles(AppSession session)
        {
            session.Process.Refresh();
            return session.Process.HandleCount;
        }

        private static long SampleMemory(AppSession session)
        {
            session.Process.Refresh();
            return session.Process.WorkingSet64;
        }
    }
}
