using System;
using System.IO;
using Xunit;

namespace MapBoard.UiTests;

/// <summary>
/// 命令行启动路径（已取消的 tile、gpx、工程包路径）的冒烟。
/// 这条链路直接关系到文件关联双击打开：之前它和启动期提示共用一个坑——在窗口渲染完成前弹 ContentDialog，
/// 会永久挂起并把后续提示一起堵死（D53）。这里用“不存在的 .mbmpkg”走最容易触发的报错分支。
/// </summary>
[Collection("UI")]
public sealed class CommandLineStartupTests
{
    [Fact]
    public void MissingPackageArgument_ShouldWarnAndKeepAppUsable()
    {
        TestData.ResetFromSeed();

        // 放在副本根目录（不在 app 里，避免污染程序目录），确保文件不存在
        string missingPackage = Path.Combine(
            TestData.TestRootDirectory,
            $"missing-{Guid.NewGuid():N}.mbmpkg");
        Assert.False(File.Exists(missingPackage));

        using AppSession session = AppSession.Start(missingPackage);

        session.DismissDialogs(quietFor: TimeSpan.FromSeconds(3));
        string dialogs = string.Join(Environment.NewLine, session.Dialogs);

        Assert.Contains("找不到文件", dialogs);
        Assert.Equal(TestEnvironment.MainWindowTitle, session.MainWindow.Title);
        Assert.False(session.HasOpenDialog());
    }
    [Fact]
    public void TileArgument_OpensMainWindowWithoutDialog()
    {
        TestData.ResetFromSeed();

        // B2 起不再有瓦片下载器，带 tile 启动应当静默落到主窗口
        using AppSession session = AppSession.Start("tile");

        session.DismissDialogs(quietFor: TimeSpan.FromSeconds(3));

        Assert.Equal(TestEnvironment.MainWindowTitle, session.MainWindow.Title);
        Assert.False(session.HasOpenDialog());
    }
}
