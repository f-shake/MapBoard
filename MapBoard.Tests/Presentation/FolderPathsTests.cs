using MapBoard.Presentation.Services;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.IO;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B11.1 起路径集合是实例：桌面三档便携判定与安卓目录算式都要可单测，且不碰真实用户目录。
    /// </summary>
    public class FolderPathsTests
    {
        [Fact]
        public void Desktop_ConfigHere_UsesRelativePathsNearProgram()
        {
            using var directory = new TestDirectory();
            string programDirectory = directory.Path;
            File.WriteAllText(Path.Combine(programDirectory, DesktopFolderPaths.ConfigHere), "");

            var paths = new DesktopFolderPaths(programDirectory, directory.GetPath("localappdata"));

            Assert.Equal("config.json", paths.ConfigPath);
            Assert.Equal("Data", paths.DataPath);
            Assert.Equal("Backup", paths.BackupPath);
            Assert.Equal("Logs", paths.LogsPath);
            Assert.Equal("Cache", paths.CachePath);
            Assert.Equal("tracks.txt", paths.TrackHistoryPath);
            Assert.Null(paths.TrackPath);
            Assert.Null(paths.PackagePath);
        }

        [Fact]
        public void Desktop_ConfigUp_UsesParentDirectoryPaths()
        {
            using var directory = new TestDirectory();
            string programDirectory = directory.CreateDirectory("app");
            File.WriteAllText(Path.Combine(programDirectory, DesktopFolderPaths.ConfigUp), "");

            var paths = new DesktopFolderPaths(programDirectory, directory.GetPath("localappdata"));

            // CONFIG_UP 档读的是 maui_config.json——保留既有（疑似历史遗留的）命名，不在本批改变行为
            Assert.Equal("maui_config.json", paths.ConfigPath);
            Assert.Equal("../Data", paths.DataPath);
            Assert.Equal("../Logs", paths.LogsPath);
        }

        [Fact]
        public void Desktop_Default_UsesLocalApplicationData()
        {
            using var directory = new TestDirectory();
            string localAppData = directory.CreateDirectory("localappdata");

            var paths = new DesktopFolderPaths(directory.Path, localAppData);

            Assert.Equal(Path.Combine(localAppData, "MapBoard", "config.json"), paths.ConfigPath);
            Assert.Equal(Path.Combine(localAppData, "MapBoard", "Data"), paths.DataPath);
            Assert.Equal(Path.Combine(localAppData, "MapBoard", "Backup"), paths.BackupPath);
        }

        [Fact]
        public void Desktop_EnsureDirectories_CreatesOriginalList()
        {
            using var directory = new TestDirectory();
            string localAppData = directory.CreateDirectory("localappdata");
            var paths = new DesktopFolderPaths(directory.Path, localAppData);

            paths.EnsureDirectories();

            Assert.True(Directory.Exists(paths.DataPath));
            Assert.True(Directory.Exists(paths.BackupPath));
            Assert.True(Directory.Exists(paths.LogsPath));
            Assert.True(Directory.Exists(paths.CachePath));
        }

        [Fact]
        public void Mobile_ComputesPathsUnderBaseDirectory()
        {
            using var directory = new TestDirectory();
            string baseDirectory = directory.CreateDirectory("appdata");
            string cacheDirectory = directory.CreateDirectory("cache");

            var paths = new MobileFolderPaths(baseDirectory, cacheDirectory);

            Assert.Equal(Path.Combine(baseDirectory, "config.json"), paths.ConfigPath);
            Assert.Equal(Path.Combine(baseDirectory, "Data"), paths.DataPath);
            Assert.Equal(Path.Combine(baseDirectory, "Track"), paths.TrackPath);
            Assert.Equal(cacheDirectory, paths.CachePath);
            // 安卓端没有这两个路径（保持原 FolderPaths 的 MAUI 分支口径）
            Assert.Null(paths.RecordsPath);
            Assert.Null(paths.TrackHistoryPath);
        }

        [Fact]
        public void Mobile_EnsureDirectories_CreatesDirectories()
        {
            using var directory = new TestDirectory();
            var paths = new MobileFolderPaths(directory.CreateDirectory("appdata"), directory.CreateDirectory("cache"));

            paths.EnsureDirectories();

            Assert.True(Directory.Exists(paths.DataPath));
            Assert.True(Directory.Exists(paths.TrackPath));
            Assert.True(Directory.Exists(paths.PackagePath));
            Assert.True(Directory.Exists(paths.LogsPath));
        }
    }
}
