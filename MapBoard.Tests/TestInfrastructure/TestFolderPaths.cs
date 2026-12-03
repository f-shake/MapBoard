using MapBoard.IO;
using System;
using System.IO;

namespace MapBoard.Tests.TestInfrastructure
{
    /// <summary>
    /// 测试用的目录集合：所有路径都落在同一个临时根目录下，可按需指定每个路径。
    /// </summary>
    public sealed class TestFolderPaths : IFolderPaths
    {
        public TestFolderPaths(string root)
        {
            Root = root ?? throw new ArgumentNullException(nameof(root));
            Directory.CreateDirectory(Root);
            DataPath = Path.Combine(Root, "Data");
            BackupPath = Path.Combine(Root, "Backup");
            LogsPath = Path.Combine(Root, "Logs");
            RecordsPath = Path.Combine(Root, "Record");
            TrackHistoryPath = Path.Combine(Root, "tracks.txt");
            TrackPath = Path.Combine(Root, "Track");
            PackagePath = Path.Combine(Root, "Package");
            CachePath = Path.Combine(Root, "Cache");
            ConfigPath = Path.Combine(Root, "config.json");
        }

        /// <summary>
        /// 根目录。
        /// </summary>
        public string Root { get; }

        public string ConfigPath { get; }

        public string DataPath { get; set; }

        public string BackupPath { get; }

        public string LogsPath { get; }

        public string RecordsPath { get; }

        public string TrackHistoryPath { get; }

        public string TrackPath { get; }

        public string PackagePath { get; }

        public string CachePath { get; }

        public void EnsureDirectories()
        {
            foreach (string directory in new[] { BackupPath, LogsPath, CachePath, DataPath, TrackPath, PackagePath })
            {
                if (!string.IsNullOrEmpty(directory) && !Directory.Exists(directory))
                {
                    Directory.CreateDirectory(directory);
                }
            }
        }
    }
}
