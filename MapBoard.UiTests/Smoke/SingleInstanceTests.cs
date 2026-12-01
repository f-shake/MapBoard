using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using Xunit;

namespace MapBoard.UiTests;

/// <summary>
/// 单实例行为：第二个进程应立即退出，不弹窗、不把已有实例带走。
/// 这条链路历史上有过“第二个实例把第一个关掉”的风险，且直接关系到文件关联双击打开。
/// </summary>
[Collection("UI")]
public sealed class SingleInstanceTests
{
    [Fact]
    public void SecondInstance_ShouldExitImmediatelyWithoutNewWindow()
    {
        using AppSession session = AppSession.Start();

        ProcessStartInfo startInfo = new ProcessStartInfo(TestEnvironment.ExecutablePath)
        {
            WorkingDirectory = TestEnvironment.AppDirectory,
            UseShellExecute = false,
        };

        using Process second = Process.Start(startInfo);
        Assert.NotNull(second);

        Assert.True(second.WaitForExit(TimeSpan.FromSeconds(15)), "第二个实例没有退出（单实例检测失效）");
        Assert.Equal(0, second.ExitCode);
        Assert.False(session.Process.HasExited, "第二个实例把已有实例一起关掉了");

        session.DismissDialogs(quietFor: TimeSpan.FromMilliseconds(500));

        IReadOnlyList<string> titles = session.GetTopLevelWindowTitles();
        Assert.Contains(TestEnvironment.MainWindowTitle, titles);
        Assert.Single(titles, t => string.Equals(t, TestEnvironment.MainWindowTitle, StringComparison.Ordinal));
    }
}
