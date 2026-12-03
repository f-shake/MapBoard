using System;
using System.IO;

namespace MapBoard.Diagnostics
{
    /// <summary>
    /// 安卓端最简日志：只追加到 <c>Logs</c> 目录下的文本文件。
    /// </summary>
    /// <remarks>
    /// MAUI 侧没有 log4net，异常又可能需要落盘（轨迹保存失败、绑定诊断汇总），
    /// 所以单独留一个不抛异常的小工具。写日志失败时只能放弃——再抛就会盖掉原始错误。
    /// </remarks>
    internal static class MauiLog
    {
        private static readonly object Sync = new object();

        private static string logsPath;

        /// <summary>
        /// 配置日志目录（组合根在启动早期调用一次；B11.1 起不再读 Core 的静态路径）。
        /// </summary>
        public static void Configure(string logsPath)
        {
            MauiLog.logsPath = logsPath;
        }

        public static void Write(string fileName, string message)
        {
            try
            {
                string directory = logsPath;
                if (string.IsNullOrEmpty(directory))
                {
                    // 组合根还没配置时放弃落盘：日志自身不能反过来影响主流程
                    return;
                }
                Directory.CreateDirectory(directory);
                string line = $"{DateTime.Now:yyyy-MM-dd HH:mm:ss} {message}{Environment.NewLine}";
                lock (Sync)
                {
                    File.AppendAllText(Path.Combine(directory, fileName), line);
                }
            }
            catch
            {
                // 日志自身失败不影响主流程
            }
        }
    }
}
