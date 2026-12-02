using MapBoard.Logging;
using System;
using System.IO;

namespace MapBoard.IO
{
    /// <summary>
    /// 路径工具
    /// </summary>
    internal static class PathUtility
    {
        /// <summary>
        /// 获取临时目录
        /// </summary>
        /// <remarks>
        /// 调用方负责删除（D38：原来没人删，每次导出/备份都在 %TEMP% 留一份与工程同体积的副本）。
        /// 约定的写法是 try/finally + <see cref="TryDeleteDirectory"/>。
        /// </remarks>
        /// <returns></returns>
        public static DirectoryInfo GetTempDir()
        {
            string tempDirectory = Path.Combine(Path.GetTempPath(), Path.GetRandomFileName());
            DirectoryInfo directory = new DirectoryInfo(tempDirectory);
            if (directory.Exists)
            {
                directory.Delete(true);
            }
            directory.Create();
            return directory;
        }

        /// <summary>
        /// 尽力删除一个临时目录。删不掉不影响主流程（例如被别的进程占用），但要按错误级别留痕——否则“已清理”只是看起来成立。
        /// </summary>
        public static void TryDeleteDirectory(DirectoryInfo directory)
        {
            if (directory == null || !directory.Exists)
            {
                return;
            }
            try
            {
                directory.Delete(true);
            }
            catch (Exception ex)
            {
                AppLogging.LogError($"临时目录清理失败：{directory.FullName}", ex);
            }
        }

        /// <summary>
        /// 尽力删除一个临时文件。删不掉不影响主流程，但要留日志。
        /// </summary>
        public static void TryDeleteFile(string path)
        {
            if (string.IsNullOrEmpty(path) || !File.Exists(path))
            {
                return;
            }
            try
            {
                File.Delete(path);
            }
            catch (Exception ex)
            {
                AppLogging.LogError($"临时文件清理失败：{path}", ex);
            }
        }
    }
}

