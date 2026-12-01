using System;
using System.IO;
using System.Linq;
using Xunit;

namespace MapBoard.UiTests;

/// <summary>
/// 损坏数据的隔离与提示：对应 B0 底账 D02（损坏 geodatabase）与 D23（损坏 layers.json）。
/// 这两条原本列在“留给手测”的清单里，现在是自动化覆盖——数据安全闸门是每次改动都必须保住的东西。
/// </summary>
[Collection("UI")]
public sealed class DataQuarantineTests
{
    [Fact]
    public void CorruptLayerConfig_ShouldWarnQuarantineAndStayQuietOnSecondStart()
    {
        TestData.ResetFromSeed();
        File.WriteAllText(TestData.LayersJsonPath, "{");

        using (AppSession session = AppSession.Start())
        {
            // 提示框是窗口渲染完才异步弹出的，等安静期再断言
            session.DismissDialogs(quietFor: TimeSpan.FromSeconds(3));
            string dialogs = string.Join(Environment.NewLine, session.Dialogs);

            Assert.Contains("图层配置已损坏", dialogs);

            string[] quarantined = Directory.GetFiles(TestData.DataDirectory, "layers.json.corrupt-*");
            Assert.Single(quarantined);
            Assert.Equal("{", File.ReadAllText(quarantined[0]));

            // 损坏不致命：提示关闭后程序以空图层列表继续运行
            Assert.Equal(TestEnvironment.MainWindowTitle, session.MainWindow.Title);
            Assert.False(session.HasOpenDialog());
        }

        // 二次启动：不再提示、不再产生新的隔离文件
        using AppSession second = AppSession.Start();
        second.DismissDialogs(quietFor: TimeSpan.FromSeconds(3));

        Assert.DoesNotContain("图层配置已损坏", string.Join(Environment.NewLine, second.Dialogs));
        Assert.Single(Directory.GetFiles(TestData.DataDirectory, "layers.json.corrupt-*"));
    }

    [Fact]
    public void CorruptGeodatabase_ShouldQuarantineAndRebuild()
    {
        TestData.ResetFromSeed();
        byte[] garbage = Enumerable.Range(1, 64).Select(i => (byte)(i % 256)).ToArray();
        File.WriteAllBytes(TestData.GeodatabasePath, garbage);

        using (AppSession session = AppSession.Start())
        {
            session.DismissDialogs(quietFor: TimeSpan.FromSeconds(3));
            string dialogs = string.Join(Environment.NewLine, session.Dialogs);

            Assert.Contains("工程数据库已损坏", dialogs);

            string[] quarantined = Directory.GetFiles(TestData.DataDirectory, "layers.geodatabase.corrupt-*");
            Assert.Single(quarantined);
            Assert.Equal(garbage, File.ReadAllBytes(quarantined[0]));

            Assert.True(
                new FileInfo(TestData.GeodatabasePath).Length > garbage.Length,
                "损坏的库被隔离后没有重建出新的空库");

            Assert.Contains("打开工程数据库失败", AppLog.ReadAll());
        }

        // 二次启动：不再提示、不再产生新的隔离文件
        using AppSession second = AppSession.Start();
        second.DismissDialogs(quietFor: TimeSpan.FromSeconds(3));

        Assert.DoesNotContain("工程数据库已损坏", string.Join(Environment.NewLine, second.Dialogs));
        Assert.Single(Directory.GetFiles(TestData.DataDirectory, "layers.geodatabase.corrupt-*"));
    }
}
