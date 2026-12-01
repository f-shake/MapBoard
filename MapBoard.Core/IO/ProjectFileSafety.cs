using MapBoard.Logging;
using System;
using System.Globalization;
using System.IO;

namespace MapBoard.IO
{
    /// <summary>
    /// 工程文件级安全操作：回滚点（改名换位）、损坏文件隔离。
    /// 只碰文件系统，不打开数据库、不涉及 ArcGIS 对象，因此可以直接单元测试。
    /// 之所以用改名而不是复制：同卷改名是原子且瞬间完成的，120 MB 的库不需要真正搬运。
    /// </summary>
    internal static class ProjectFileSafety
    {
        private const string TimestampFormat = "yyyyMMdd_HHmmss_fff";
        private const string RollbackSuffix = ".rollback-";
        private const string CorruptSuffix = ".corrupt-";

        /// <summary>
        /// 为文件创建回滚点：把原文件改名为同目录下的 <c>&lt;文件名&gt;.rollback-&lt;时间戳&gt;</c>。
        /// </summary>
        /// <returns>回滚点路径；原文件不存在时返回 null</returns>
        public static string CreateRollbackPoint(string path)
        {
            if (string.IsNullOrEmpty(path))
            {
                throw new ArgumentException("路径不能为空", nameof(path));
            }
            if (!File.Exists(path))
            {
                return null;
            }

            string rollbackPath = BuildSiblingPath(path, RollbackSuffix);
            File.Move(path, rollbackPath);
            return rollbackPath;
        }

        /// <summary>
        /// 导入成功后删除回滚点
        /// </summary>
        public static void CommitRollbackPoint(string rollbackPath)
        {
            if (string.IsNullOrEmpty(rollbackPath))
            {
                return;
            }
            if (File.Exists(rollbackPath))
            {
                File.Delete(rollbackPath);
            }
        }

        /// <summary>
        /// 用回滚点恢复目标文件（目标处已有的文件会被覆盖）
        /// </summary>
        public static void RestoreRollbackPoint(string rollbackPath, string targetPath)
        {
            if (string.IsNullOrEmpty(rollbackPath))
            {
                throw new ArgumentException("回滚点路径不能为空", nameof(rollbackPath));
            }
            if (!File.Exists(rollbackPath))
            {
                throw new FileNotFoundException($"找不到回滚点“{rollbackPath}”，无法恢复原文件。", rollbackPath);
            }
            if (File.Exists(targetPath))
            {
                File.Delete(targetPath);
            }
            File.Move(rollbackPath, targetPath);
        }

        /// <summary>
        /// 把损坏文件改名为 <c>&lt;文件名&gt;.corrupt-&lt;时间戳&gt;</c> 保留证据。
        /// 只改名，不改内容。
        /// </summary>
        /// <returns>隔离后的新路径</returns>
        public static string Quarantine(string path)
        {
            if (string.IsNullOrEmpty(path))
            {
                throw new ArgumentException("路径不能为空", nameof(path));
            }
            if (!File.Exists(path))
            {
                throw new FileNotFoundException($"要隔离的文件不存在：“{path}”", path);
            }

            string quarantinePath = BuildSiblingPath(path, CorruptSuffix);
            File.Move(path, quarantinePath);
            AppLogging.LogError($"检测到损坏的文件，已改名保留：{path} -> {quarantinePath}");
            return quarantinePath;
        }

        /// <summary>
        /// 生成同目录下带时间戳后缀的路径；同名冲突时加序号，避免与上一次的隔离文件撞名。
        /// </summary>
        private static string BuildSiblingPath(string path, string suffix)
        {
            string directory = Path.GetDirectoryName(path);
            string fileName = Path.GetFileName(path);
            string stamp = DateTime.Now.ToString(TimestampFormat, CultureInfo.InvariantCulture);
            string candidate = Path.Combine(directory, $"{fileName}{suffix}{stamp}");
            int index = 2;
            while (File.Exists(candidate) || Directory.Exists(candidate))
            {
                candidate = Path.Combine(directory, $"{fileName}{suffix}{stamp}-{index}");
                index++;
            }
            return candidate;
        }
    }
}
