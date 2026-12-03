using MapBoard.IO;
using System.IO;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 安卓端的目录集合（纯路径计算，不依赖 MAUI/Android 类型，便于单测）。
    /// </summary>
    /// <remarks>
    /// 路径算式与 B11 之前 <c>FolderPaths</c> 的 MAUI 分支逐字一致：
    /// 基目录用 <c>Environment.GetFolderPath(LocalApplicationData)</c>（Android 上不再拼 <c>MapBoard</c> 子目录），
    /// 缓存目录用 <c>Path.GetTempPath()</c>。这两处刻意不用 <c>FileSystem.Current</c>——
    /// 只要差一个字符，旧配置/轨迹/瓦片缓存就全部“丢失”，等价性核对留到后续独立批。
    /// </remarks>
    public sealed class MobileFolderPaths : IFolderPaths
    {
        /// <summary>
        /// 用固定的基目录与缓存目录构造（测试可直接指定临时目录）。
        /// </summary>
        public MobileFolderPaths(string baseDirectory, string cacheDirectory)
        {
            ConfigPath = Path.Combine(baseDirectory, "config.json");
            BackupPath = Path.Combine(baseDirectory, "Backup");
            LogsPath = Path.Combine(baseDirectory, "Logs");
            DataPath = Path.Combine(baseDirectory, "Data");
            TrackPath = Path.Combine(baseDirectory, "Track");
            PackagePath = Path.Combine(baseDirectory, "Package");
            CachePath = cacheDirectory;
        }

        /// <inheritdoc />
        public string ConfigPath { get; }

        /// <inheritdoc />
        public string DataPath { get; }

        /// <inheritdoc />
        public string BackupPath { get; }

        /// <inheritdoc />
        public string LogsPath { get; }

        /// <inheritdoc />
        public string RecordsPath => null;

        /// <inheritdoc />
        public string TrackHistoryPath => null;

        /// <inheritdoc />
        public string TrackPath { get; }

        /// <inheritdoc />
        public string PackagePath { get; }

        /// <inheritdoc />
        public string CachePath { get; }

        /// <inheritdoc />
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
