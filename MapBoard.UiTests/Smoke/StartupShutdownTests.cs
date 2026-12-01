using System;
using System.Diagnostics;
using Xunit;

namespace MapBoard.UiTests;

/// <summary>
/// 启动与关闭的窗口层冒烟。这些原本是 B0 阶段靠人眼确认的部分，改成自动化后每次改动都能跑。
/// </summary>
[Collection("UI")]
public sealed class StartupShutdownTests
{
    [Fact]
    public void Startup_ShouldShowMainWindowWithTitle()
    {
        using AppSession session = AppSession.Start();

        Assert.NotNull(session.MainWindow);
        Assert.Equal(TestEnvironment.MainWindowTitle, session.MainWindow.Title);
        Assert.True(session.Process.MainWindowHandle != IntPtr.Zero, "进程没有主窗口句柄");
    }

    [Fact]
    public void Startup_ShouldNotShowFatalDialog()
    {
        using AppSession session = AppSession.Start();

        // 启动期提示是渲染完才异步弹出的，等安静期把迟到的对话框收全。
        // “部分底图加载失败”在离线测试环境属预期（底图是用户真实路径的文件），不判失败；
        // 这里只拦真正致命的提示。
        session.DismissDialogs(quietFor: TimeSpan.FromSeconds(3));

        string allText = string.Join(Environment.NewLine, session.Dialogs) + session.GetMainWindowText();

        // 窗口初始化失败时 MainWindowBase 会弹“初始化失败，程序将无法正常运行”并照常显示窗口，
        // 只靠“进程没退出”或“标题对”都会漏掉，必须按文案拦。
        Assert.DoesNotContain("初始化失败", allText);
        Assert.DoesNotContain("未捕获的异常", allText);
        Assert.DoesNotContain("未处理的异常", allText);
        Assert.DoesNotContain("启动失败", allText);

        // 注意：全局异常处理只在 Release 下注册（App.xaml.cs 的 #if !DEBUG），
        // 测试跑的是 Debug 产物，所以“未捕获的异常”这条断言只是兜底，真正有效的是上面的初始化失败文案。
        string log = AppLog.ReadAll();
        Assert.DoesNotContain("窗口初始化失败", log);
        Assert.DoesNotContain("未捕获的异常", log);
    }

    [Fact]
    public void Startup_ShouldLogPortablePathAndPerfAnchor()
    {
        using AppSession session = AppSession.Start();

        string line = AppLog.WaitForLine("程序目录：.*", TimeSpan.FromSeconds(20));

        Assert.Contains(TestEnvironment.AppDirectory, line, StringComparison.OrdinalIgnoreCase);

        // 性能锚点行是 scripts\measure-baseline.ps1 的唯一抓取依据，改掉它就等于静默废掉性能基线
        string anchor = AppLog.WaitForLine("性能锚点:主窗口就绪 .*", TimeSpan.FromSeconds(20));
        Assert.Contains("性能锚点:主窗口就绪", anchor);
        Assert.Contains("程序启动", AppLog.ReadAll());
    }

    [Fact]
    public void Startup_ShouldBeReadyWithin20Seconds()
    {
        using AppSession session = AppSession.Start();

        Assert.True(
            session.StartupElapsed < TimeSpan.FromSeconds(20),
            $"就绪耗时 {session.StartupElapsed.TotalSeconds:F1} s，超过 20 s 上限（B0 冷启动基线约 1.6 s）");
    }

    [Fact]
    public void Close_ShouldExitWithin10Seconds()
    {
        AppSession session = AppSession.Start();

        // 先关掉启动提示，再单独量关闭耗时（B0 基线 0.8~1.0 s）
        session.DismissDialogs();

        Stopwatch watch = Stopwatch.StartNew();
        session.Close();
        watch.Stop();

        Assert.True(
            watch.Elapsed < TestEnvironment.ShutdownTimeout,
            $"关闭耗时 {watch.Elapsed.TotalSeconds:F1} s，超过 {TestEnvironment.ShutdownTimeout.TotalSeconds:F0} s 上限（B0 基线 0.8~1.0 s）");

        Assert.Equal(0, session.ExitCode);
        Assert.Contains("程序正常关闭", AppLog.ReadAll());
    }
}
