using MapBoard.Tests.TestInfrastructure;
using System;
using System.IO;
using System.Text.Json;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B11.1：<c>Config.Instance</c> 改成 <see cref="Config.Load(string)"/> 后，加载/导出/导入的语义要锁住。
    /// </summary>
    public class ConfigLoadTests
    {
        [Fact]
        public void Load_MissingFile_ReturnsDefaultsWithoutLoadError()
        {
            using var directory = new TestDirectory();
            string path = directory.GetPath("config.json");

            Config config = Config.Load(path);

            Assert.Null(config.LoadError);
            Assert.Equal(0, config.Theme);
            Assert.Equal(1000, config.HttpTimeOut);
            // Save() 应该写到 Load 时给的路径
            config.Save();
            Assert.True(File.Exists(path));
        }

        [Fact]
        public void Load_CorruptJson_FallsBackToDefaultsAndRecordsError()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("config.json", "{ 这不是 JSON");

            Config config = Config.Load(path);

            Assert.NotNull(config.LoadError);
            Assert.Equal(1000, config.HttpTimeOut);
        }

        [Fact]
        public void Load_LegacyDarkThemeMinusOne_NormalizesToTwo()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("config.json", "{\"Theme\":-1}");

            Config config = Config.Load(path);

            // D77：旧配置用 -1 表示暗色，主题消费方只认 2
            Assert.Equal(2, config.Theme);
        }

        [Fact]
        public void Load_ReadsValues_AndSaveRoundTrips()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("config.json",
                "{\"GpxSpeedSmoothWindow\":7,\"Theme\":1,\"HttpTimeOut\":2500}");

            Config config = Config.Load(path);
            Assert.Equal(7, config.GpxSpeedSmoothWindow);
            Assert.Equal(1, config.Theme);
            Assert.Equal(2500, config.HttpTimeOut);

            config.GpxSpeedSmoothWindow = 9;
            config.Save();

            Config reloaded = Config.Load(path);
            Assert.Equal(9, reloaded.GpxSpeedSmoothWindow);
            Assert.Equal(2500, reloaded.HttpTimeOut);
        }

        [Fact]
        public void Save_ToExplicitPath_DoesNotChangeLoadedPath()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("config.json", "{\"GpxSpeedSmoothWindow\":7}");
            string exportPath = directory.GetPath("exported.mbconfig");

            Config config = Config.Load(path);
            config.GpxSpeedSmoothWindow = 11;
            config.Save(exportPath);

            Assert.True(File.Exists(exportPath));
            Assert.Equal(11, JsonDocument.Parse(File.ReadAllText(exportPath)).RootElement
                .GetProperty("GpxSpeedSmoothWindow").GetInt32());
            // 默认路径那份还没被改，说明 Save(path) 没有偷偷改 configPath
            Assert.Equal(7, Config.Load(path).GpxSpeedSmoothWindow);
        }

        [Fact]
        public void LoadFrom_AppliesAnotherFilesSettings()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("config.json", "{\"TapToSelect\":false}");
            string importPath = directory.CreateFile("imported.mbconfig", "{\"TapToSelect\":true,\"MaxBackupCount\":5}");

            Config config = Config.Load(path);
            Assert.False(config.TapToSelect);

            config.LoadFrom(importPath);

            Assert.True(config.TapToSelect);
            Assert.Equal(5, config.MaxBackupCount);
        }

        [Fact]
        public void Load_EmptyPath_ThrowsArgumentException()
        {
            Assert.Throws<ArgumentException>(() => Config.Load(""));
            Assert.Throws<ArgumentException>(() => Config.Load(null));
        }
    }
}
