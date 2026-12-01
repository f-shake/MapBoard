using System;
using System.IO;

namespace MapBoard.UiTests;

/// <summary>
/// UI 测试的环境定位。
/// 被测程序必须是便携副本（目录内含 CONFIG_HERE），否则程序会把数据写进真实 %LocalAppData%\MapBoard。
/// 默认副本目录为 C:\Running\MapBoard-test\app，可用环境变量 MAPBOARD_UITEST_APP 覆盖。
/// </summary>
internal static class TestEnvironment
{
    public const string AppDirectoryVariable = "MAPBOARD_UITEST_APP";

    private const string DefaultAppDirectory = @"C:\Running\MapBoard-test\app";

    /// <summary>主窗口标题，也是 UIA 里识别主窗口的依据。</summary>
    public const string MainWindowTitle = "地图画板";

    public static string AppDirectory
    {
        get
        {
            string configured = Environment.GetEnvironmentVariable(AppDirectoryVariable);
            return string.IsNullOrWhiteSpace(configured) ? DefaultAppDirectory : configured;
        }
    }

    public static string ExecutablePath => Path.Combine(AppDirectory, "MapBoard.exe");

    public static string LogPath => Path.Combine(AppDirectory, "Logs", "MapBoard.log");

    /// <summary>启动到主窗口出现的上限：B0 实测冷启动约 1.6 s，留足 ArcGIS 首次初始化余量。</summary>
    public static TimeSpan StartupTimeout => TimeSpan.FromSeconds(60);

    /// <summary>关闭到进程退出的上限：B0 实测 0.8~1.0 s，超时即认为存在生命周期缺陷。</summary>
    public static TimeSpan ShutdownTimeout => TimeSpan.FromSeconds(10);

    /// <summary>
    /// 校验副本可用。缺程序或缺 CONFIG_HERE 时直接失败，并且说清怎么修——
    /// 非便携副本会把数据写进真实数据目录，这种错误必须挡在启动之前。
    /// </summary>
    public static void EnsurePrepared()
    {
        if (!File.Exists(ExecutablePath))
        {
            throw new InvalidOperationException(
                $"找不到被测程序：{ExecutablePath}。先运行 scripts\\prepare-testenv.ps1（或 scripts\\verify-ui.ps1）准备便携副本。");
        }

        if (!File.Exists(Path.Combine(AppDirectory, "CONFIG_HERE")))
        {
            throw new InvalidOperationException(
                $"被测目录缺少 CONFIG_HERE：{AppDirectory}。非便携副本会把数据写进真实 %LocalAppData%\\MapBoard，拒绝执行。先运行 scripts\\prepare-testenv.ps1 重建副本。");
        }
    }
}
