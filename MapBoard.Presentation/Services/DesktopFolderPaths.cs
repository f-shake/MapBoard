using MapBoard.IO;
using System;
using System.IO;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 桌面端的目录集合。
    /// </summary>
    /// <remarks>
    /// 从 Core 的静态 <c>FolderPaths</c> 原样搬来，路径算式、目录名与便携模式判定都不变：
    /// 程序目录有 <c>CONFIG_HERE</c> → 相对路径放在程序目录；有 <c>CONFIG_UP</c> → 相对路径放在上级目录；
    /// 都没有 → <c>%LocalAppData%\MapBoard</c>。便携两档刻意保留相对路径（依赖进程当前目录），
    /// 改成绝对路径会改变“目录”菜单与 config.json 的解析结果，不在本批范围内。
    /// 放在共享层而不是桌面工程，是为了让测试工程能直接构造它验证三档判定。
    /// </remarks>
    public sealed class DesktopFolderPaths : IFolderPaths
    {
        /// <summary>
        /// 需要把配置放在程序同级目录时，在程序目录下新建以该字符串为文件名的空文件。
        /// </summary>
        public const string ConfigHere = "CONFIG_HERE";

        /// <summary>
        /// 需要把配置放在程序上级目录时，在程序目录下新建以该字符串为文件名的空文件。
        /// </summary>
        public const string ConfigUp = "CONFIG_UP";

        /// <summary>
        /// 按程序目录与默认的本地应用数据目录算路径。
        /// </summary>
        /// <param name="programDirectory">程序所在目录（<c>ApplicationInfo.ProgramDirectoryPath</c>）。</param>
        /// <param name="localApplicationDataDirectory">本地应用数据根目录；为 null 时取系统默认值。</param>
        public DesktopFolderPaths(string programDirectory, string localApplicationDataDirectory = null)
        {
            if (string.IsNullOrEmpty(programDirectory))
            {
                throw new ArgumentException("程序目录不能为空", nameof(programDirectory));
            }
            if (localApplicationDataDirectory == null)
            {
                localApplicationDataDirectory = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            }

            if (File.Exists(Path.Combine(programDirectory, ConfigHere)))
            {
                ConfigPath = "config.json";
                TrackHistoryPath = "tracks.txt";
                DataPath = "Data";
                BackupPath = "Backup";
                RecordsPath = "Record";
                LogsPath = "Logs";
                CachePath = "Cache";
            }
            else if (File.Exists(Path.Combine(programDirectory, ConfigUp)))
            {
                // CONFIG_UP 档读的是 maui_config.json，这是既有行为（与 CONFIG_HERE 档不同名）；
                // 疑似历史遗留，但本批只做静态访问点清零，不改路径语义。
                ConfigPath = "maui_config.json";
                TrackHistoryPath = "tracks.txt";
                DataPath = "../Data";
                BackupPath = "../Backup";
                RecordsPath = "../Record";
                LogsPath = "../Logs";
                CachePath = "../Cache";
            }
            else
            {
                string folder = Path.Combine(localApplicationDataDirectory, "MapBoard");
                ConfigPath = Path.Combine(folder, "config.json");
                TrackHistoryPath = Path.Combine(folder, "tracks.txt");
                DataPath = Path.Combine(folder, "Data");
                BackupPath = Path.Combine(folder, "Backup");
                RecordsPath = Path.Combine(folder, "Record");
                LogsPath = Path.Combine(folder, "Logs");
                CachePath = Path.Combine(folder, "Cache");
            }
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
        public string RecordsPath { get; }

        /// <inheritdoc />
        public string TrackHistoryPath { get; }

        /// <inheritdoc />
        public string TrackPath => null;

        /// <inheritdoc />
        public string PackagePath => null;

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
