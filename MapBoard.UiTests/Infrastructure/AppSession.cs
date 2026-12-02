using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading;
using FlaUI.Core;
using FlaUI.Core.AutomationElements;
using FlaUI.Core.Definitions;
using FlaUI.UIA3;

namespace MapBoard.UiTests;

/// <summary>
/// 一次被测程序实例的生命周期：启动 → 等主窗口 → 记录并关闭模态提示 → 优雅关闭。
/// 无论用例成功还是失败，Dispose 都会清理进程树——否则残留实例会占住单实例 IPC（TCP 23456），
/// 让后续用例全部误报“已存在正在运行的程序”。
///
/// 注意：本程序的提示框是 iNKORE（原 ModernWpf）的 ContentDialog，渲染在**主窗口内部**，
/// 不是独立顶层窗口。所以模态框要从主窗口的 UIA 子树里找，按 <c>PrimaryButton</c> 标记识别。
/// </summary>
internal sealed class AppSession : IDisposable
{
    /// <summary>
    /// iNKORE ContentDialog 主按钮的固定 AutomationId。
    /// 注意不能只看 AutomationId：主窗口工具栏的“导入/导出/目录/绘制”也复用了这个名字，
    /// 必须同时按按钮文案过滤，否则会误点工具栏。
    /// </summary>
    private const string DialogPrimaryButtonAutomationId = "PrimaryButton";

    /// <summary>提示框主按钮的文案白名单（确定/关闭/是/否/重试）。</summary>
    private static readonly string[] DialogButtonNames = { "确定", "关闭", "是", "否", "重试", "OK", "取消" };

    private static readonly TimeSpan DialogPollInterval = TimeSpan.FromMilliseconds(250);

    /// <summary>提示框的关闭等待上限，防止一个不响应关闭的对话框把整条用例挂死。</summary>
    private static readonly TimeSpan DialogTimeout = TimeSpan.FromSeconds(20);

    private readonly Application _application;
    private readonly UIA3Automation _automation;
    private readonly Stopwatch _startupWatch;
    private readonly List<string> _dialogs = new();
    private bool _closed;

    private AppSession(Application application, UIA3Automation automation, Stopwatch startupWatch)
    {
        _application = application;
        _automation = automation;
        _startupWatch = startupWatch;

        // FlaUI 5.0 的 Application 只暴露 ProcessId；Process 对象自己取，kill / HasExited 都靠它
        Process = Process.GetProcessById(application.ProcessId);
    }

    public Process Process { get; }

    public Window MainWindow { get; private set; }

    /// <summary>从进程创建到主窗口可见的耗时。</summary>
    public TimeSpan StartupElapsed { get; private set; }

    /// <summary>本次运行中关闭过的提示框文本快照，供断言使用。</summary>
    public IReadOnlyList<string> Dialogs => _dialogs;

    public int ExitCode { get; private set; }

    /// <summary>
    /// 启动被测程序并等到主窗口出现。允许传命令行参数（tile / gpx / 工程包路径），
    /// 用来免点击直达场景。
    /// </summary>
    public static AppSession Start(params string[] arguments)
    {
        TestEnvironment.EnsurePrepared();
        KillLeftoverProcesses();
        AppLog.Reset();

        Exception lastError = null;

        for (int attempt = 1; attempt <= 3; attempt++)
        {
            AppSession session = Launch(arguments);
            try
            {
                session.WaitForMainWindow();
                return session;
            }
            catch (Exception ex) when (ex is InvalidOperationException or TimeoutException)
            {
                lastError = ex;
                string log = AppLog.ReadAll();
                session.Dispose();

                // 上一轮残留实例（或端口回收慢）导致被单实例挡回时重试，其余失败直接抛出
                if (!log.Contains("已存在正在运行的程序"))
                {
                    throw;
                }

                Thread.Sleep(TimeSpan.FromSeconds(1));
                KillLeftoverProcesses();
                AppLog.Reset();
            }
        }

        throw new InvalidOperationException(
            $"启动被测程序失败：重试 3 次仍被单实例检测挡回。{Environment.NewLine}{lastError?.Message}", lastError);
    }

    /// <summary>当前所有顶层窗口标题（诊断用，也用于单实例断言）。</summary>
    public IReadOnlyList<string> GetTopLevelWindowTitles()
    {
        return GetTopLevelWindows().Select(w => w.Title ?? string.Empty).ToArray();
    }

    /// <summary>
    /// 取标题包含指定文本的顶层窗口；找不到返回 null。
    /// </summary>
    public Window FindTopLevelWindow(string titlePart)
    {
        return GetTopLevelWindows().FirstOrDefault(w => (w.Title ?? string.Empty).Contains(titlePart, StringComparison.Ordinal));
    }

    /// <summary>
    /// 关闭一个顶层窗口（供“反复开关窗口”的用例使用）。
    /// </summary>
    public void CloseWindow(Window window)
    {
        RequestClose(window);
    }

    /// <summary>
    /// 在所有顶层窗口（含弹出层）里按名称找一个元素；找不到返回 null。
    /// 菜单浮出层（MenuFlyout）会渲染在独立的弹出窗口里，只在主窗口子树里找会漏。
    /// </summary>
    public AutomationElement FindElementByNameInAllWindows(string name)
    {
        foreach (Window window in GetTopLevelWindows())
        {
            try
            {
                AutomationElement element = window.FindFirstDescendant(cf => cf.ByName(name));
                if (element != null)
                {
                    return element;
                }
            }
            catch (Exception)
            {
            }
        }
        return null;
    }

    /// <summary>主窗口当前 UIA 树里的全部可见文本（含正在显示的提示框文案）。</summary>
    public string GetMainWindowText()
    {
        try
        {
            return string.Join(
                " | ",
                MainWindow
                    .FindAllDescendants()
                    .Select(e => e.Name)
                    .Where(name => !string.IsNullOrWhiteSpace(name))
                    .Select(name => name.Trim())
                    .Distinct());
        }
        catch (Exception)
        {
            return string.Empty;
        }
    }

    /// <summary>当前是否有提示框（ContentDialog）打开。</summary>
    public bool HasOpenDialog()
    {
        return FindDialogPrimaryButton() != null;
    }

    /// <summary>
    /// 关闭当前打开的所有提示框，直到连续一段“安静期”没有新弹框。
    /// 启动期提示（数据隔离、底图加载错误等）是渲染完才异步弹出的，所以断言前必须先等安静期。
    /// </summary>
    public void DismissDialogs(TimeSpan? quietFor = null)
    {
        TimeSpan quiet = quietFor ?? TimeSpan.FromMilliseconds(750);
        DateTime deadline = DateTime.UtcNow + DialogTimeout;
        DateTime quietSince = DateTime.UtcNow;
        int closed = 0;

        while (DateTime.UtcNow < deadline)
        {
            Button primary = FindDialogPrimaryButton();

            if (primary != null)
            {
                quietSince = DateTime.UtcNow;
                string snapshot = GetMainWindowText();
                if (!_dialogs.Contains(snapshot))
                {
                    _dialogs.Add(snapshot);
                }

                PressButton(primary);
                closed++;
            }
            else if (DateTime.UtcNow - quietSince >= quiet)
            {
                return;
            }

            Thread.Sleep(DialogPollInterval);
        }

        throw new TimeoutException(
            $"关闭提示框超时（已处理 {closed} 个，仍未安静）。已知提示框：{string.Join(" / ", _dialogs)}");
    }

    /// <summary>
    /// 关闭主窗口并等待进程退出。超时说明存在生命周期缺陷（事件未退订、后台任务未停等），
    /// 会强制结束进程树后抛异常，避免影响后续用例。
    /// </summary>
    public void Close()
    {
        if (_closed)
        {
            return;
        }

        _closed = true;

        try
        {
            DismissDialogs();
            if (!Process.HasExited)
            {
                RequestClose(MainWindow);

                if (!WaitForExit(TestEnvironment.ShutdownTimeout))
                {
                    KillProcessTree();
                    throw new TimeoutException(
                        $"主窗口关闭后进程未在 {TestEnvironment.ShutdownTimeout.TotalSeconds:F0} s 内退出（B0 基线 0.8~1.0 s）。"
                        + Environment.NewLine + "日志尾部：" + Tail(AppLog.ReadAll(), 1500));
                }
            }

            // 退出码取自 Application 而不是 GetProcessById 拿到的 Process：
            // 后者不是本对象启动的，读 ExitCode 会抛“Process was not started by this object”。
            ExitCode = _application.ExitCode;
        }
        finally
        {
            if (!Process.HasExited)
            {
                KillProcessTree();
            }
        }
    }

    public void Dispose()
    {
        try
        {
            if (!_closed)
            {
                try
                {
                    Close();
                }
                catch (Exception)
                {
                    // 用例失败路径上不再抛，先保证进程被清理
                }
            }
        }
        finally
        {
            if (!Process.HasExited)
            {
                KillProcessTree();
            }

            DisposeQuietly(_application);
            DisposeQuietly(_automation);
            Process.Dispose();
        }
    }

    private static AppSession Launch(string[] arguments)
    {
        ProcessStartInfo startInfo = new ProcessStartInfo(TestEnvironment.ExecutablePath)
        {
            // App.xaml.cs 自己会把 CWD 设为 exe 目录；这里显式给对，保证日志“当前目录”一行可断言
            WorkingDirectory = TestEnvironment.AppDirectory,
            UseShellExecute = false,
        };

        foreach (string argument in arguments)
        {
            startInfo.ArgumentList.Add(argument);
        }

        UIA3Automation automation = new UIA3Automation();

        // 计时从进程创建之前开始，口径与 B0 冷启动基线一致（进程创建 → 主窗口可见）
        Stopwatch startupWatch = Stopwatch.StartNew();

        Application application;
        try
        {
            application = Application.Launch(startInfo);
        }
        catch (Exception)
        {
            // Launch 失败时 AppSession 还没构造，UIA 自动化对象必须在这里释放，否则重试会累积 COM 引用
            automation.Dispose();
            throw;
        }

        return new AppSession(application, automation, startupWatch);
    }

    private void WaitForMainWindow()
    {
        DateTime deadline = DateTime.UtcNow + TestEnvironment.StartupTimeout;

        while (DateTime.UtcNow < deadline)
        {
            if (Process.HasExited)
            {
                // GetProcessById 拿到的 Process 读 ExitCode 会抛异常，退出码必须取自 Application
                throw new InvalidOperationException(
                    $"被测程序在显示主窗口前退出（退出码 {_application.ExitCode}）。日志：{Tail(AppLog.ReadAll(), 2000)}");
            }

            Window main = GetTopLevelWindows()
                .FirstOrDefault(w => string.Equals(w.Title, TestEnvironment.MainWindowTitle, StringComparison.Ordinal));

            if (main != null)
            {
                MainWindow = main;
                StartupElapsed = _startupWatch.Elapsed;
                return;
            }

            Thread.Sleep(150);
        }

        throw new TimeoutException(
            $"等待主窗口“{TestEnvironment.MainWindowTitle}”超时（{TestEnvironment.StartupTimeout.TotalSeconds:F0} s）。"
            + Environment.NewLine + "日志：" + Tail(AppLog.ReadAll(), 2000));
    }

    private Window[] GetTopLevelWindows()
    {
        try
        {
            return _automation
                .GetDesktop()
                .FindAllChildren(cf => cf.ByProcessId(Process.Id).And(cf.ByControlType(ControlType.Window)))
                .Select(e => e.AsWindow())
                .ToArray();
        }
        catch (Exception)
        {
            // 进程正在退出或 UIA 暂时不可用时返回空，外层循环会重试
            return Array.Empty<Window>();
        }
    }

    private Button FindDialogPrimaryButton()
    {
        if (MainWindow == null)
        {
            return null;
        }

        try
        {
            AutomationElement[] candidates = MainWindow.FindAllDescendants(
                cf => cf.ByAutomationId(DialogPrimaryButtonAutomationId).And(cf.ByControlType(ControlType.Button)));

            foreach (AutomationElement candidate in candidates)
            {
                string name = (candidate.Name ?? string.Empty).Trim();
                if (DialogButtonNames.Contains(name, StringComparer.Ordinal))
                {
                    return candidate.AsButton();
                }
            }

            return null;
        }
        catch (Exception)
        {
            return null;
        }
    }

    /// <summary>
    /// 优先用 UIA 的 Invoke 模式而不是坐标点击：与 DPI、多屏、窗口位置无关。
    /// Invoke 不可用时退回 Click。
    /// </summary>
    private static void PressButton(Button button)
    {
        try
        {
            button.Invoke();
            return;
        }
        catch (Exception)
        {
        }

        try
        {
            button.Click();
        }
        catch (Exception)
        {
        }
    }

    private static void RequestClose(Window window)
    {
        if (window == null)
        {
            return;
        }

        try
        {
            window.Close();
        }
        catch (Exception)
        {
            try
            {
                window.Patterns.Window.Pattern?.Close();
            }
            catch (Exception)
            {
            }
        }
    }

    private void KillProcessTree()
    {
        try
        {
            Process.Kill(entireProcessTree: true);
            Process.WaitForExit(5000);
        }
        catch (Exception)
        {
        }
    }

    /// <summary>轮询等待进程退出；用 Application.HasExited 而不是 Process.WaitForExit，语义更稳。</summary>
    private bool WaitForExit(TimeSpan timeout)
    {
        DateTime deadline = DateTime.UtcNow + timeout;

        while (DateTime.UtcNow < deadline)
        {
            if (_application.HasExited)
            {
                return true;
            }

            Thread.Sleep(100);
        }

        return _application.HasExited;
    }

    /// <summary>
    /// 只清理“这个副本目录里那个 exe”的残留进程：用户自己开着的画板不能被测试误杀。
    /// </summary>
    private static void KillLeftoverProcesses()
    {
        string expectedPath = Path.GetFullPath(TestEnvironment.ExecutablePath);

        foreach (Process process in Process.GetProcessesByName("MapBoard"))
        {
            try
            {
                string processPath = process.MainModule?.FileName;
                if (processPath != null
                    && string.Equals(Path.GetFullPath(processPath), expectedPath, StringComparison.OrdinalIgnoreCase))
                {
                    process.Kill(entireProcessTree: true);
                    process.WaitForExit(5000);
                }
            }
            catch (Exception)
            {
            }
            finally
            {
                process.Dispose();
            }
        }
    }

    private static void DisposeQuietly(IDisposable disposable)
    {
        try
        {
            disposable?.Dispose();
        }
        catch (Exception)
        {
        }
    }

    private static string Tail(string text, int characters)
    {
        if (string.IsNullOrEmpty(text))
        {
            return "（日志为空）";
        }

        return text.Length <= characters ? text : "…（截断）" + text.Substring(text.Length - characters);
    }
}
