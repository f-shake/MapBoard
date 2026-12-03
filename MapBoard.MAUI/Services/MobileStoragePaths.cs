using MapBoard.IO;
using MapBoard.Presentation.Services;
using System;
using System.IO;
using System.Runtime.InteropServices;

namespace MapBoard.Services
{
    /// <summary>
    /// 安卓端的唯一路径源：<see cref="IFolderPaths"/> 与 <see cref="IMobileStoragePaths"/> 的实现。
    /// </summary>
    /// <remarks>
    /// 路径计算本身放在共享层 <see cref="MobileFolderPaths"/>（可在单测里用临时目录验证）；
    /// 这里只负责按当前平台算基目录——算式与 B11 之前 Core 的静态 <c>FolderPaths</c> 完全一致。
    /// </remarks>
    public sealed class MobileStoragePaths : IMobileStoragePaths
    {
        private readonly MobileFolderPaths paths;

        /// <summary>
        /// 用指定的路径集合构造（组合根负责先算好基目录）。
        /// </summary>
        public MobileStoragePaths(MobileFolderPaths paths)
        {
            this.paths = paths ?? throw new ArgumentNullException(nameof(paths));
        }

        /// <summary>
        /// 按当前运行平台创建：Android 的基目录是 <c>LocalApplicationData</c> 本身，
        /// 其它平台（本机调试宿主的 Windows 目标）会再拼一层 <c>MapBoard</c>。
        /// </summary>
        public static MobileStoragePaths CreateForCurrentPlatform()
        {
            string folder = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
            if (!RuntimeInformation.RuntimeIdentifier.StartsWith("android", StringComparison.OrdinalIgnoreCase))
            {
                folder = Path.Combine(folder, "MapBoard");
            }
            return new MobileStoragePaths(new MobileFolderPaths(folder, Path.GetTempPath()));
        }

        /// <inheritdoc />
        public string ConfigPath => paths.ConfigPath;

        /// <inheritdoc />
        public string DataPath => paths.DataPath;

        /// <inheritdoc />
        public string BackupPath => paths.BackupPath;

        /// <inheritdoc />
        public string LogsPath => paths.LogsPath;

        /// <inheritdoc />
        public string RecordsPath => paths.RecordsPath;

        /// <inheritdoc />
        public string TrackHistoryPath => paths.TrackHistoryPath;

        /// <inheritdoc />
        public string TrackPath => paths.TrackPath;

        /// <inheritdoc />
        public string PackagePath => paths.PackagePath;

        /// <inheritdoc />
        public string CachePath => paths.CachePath;

        /// <inheritdoc />
        public void EnsureDirectories() => paths.EnsureDirectories();
    }
}
