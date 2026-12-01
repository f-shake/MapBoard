using System;
using System.Diagnostics;

namespace MapBoard.Logging
{
    /// <summary>
    /// Core 层的日志出口。log4net 只在桌面端初始化，Core 不直接依赖日志框架：
    /// 由启动方（桌面端 App）注入具体实现，未注入时退化为 <see cref="Trace"/>，保证任何调用都不会因为日志而抛异常。
    /// </summary>
    public static class AppLogging
    {
        /// <summary>
        /// 错误日志处理器（可为 null）
        /// </summary>
        public static Action<string, Exception> ErrorHandler { get; set; }

        /// <summary>
        /// 普通信息日志处理器（可为 null）
        /// </summary>
        public static Action<string> InfoHandler { get; set; }

        /// <summary>
        /// 记录错误
        /// </summary>
        public static void LogError(string message, Exception exception = null)
        {
            Action<string, Exception> handler = ErrorHandler;
            if (handler != null)
            {
                handler(message, exception);
            }
            else
            {
                Trace.TraceError($"{message}{Environment.NewLine}{exception}");
            }
        }

        /// <summary>
        /// 记录普通信息
        /// </summary>
        public static void LogInfo(string message)
        {
            Action<string> handler = InfoHandler;
            if (handler != null)
            {
                handler(message);
            }
            else
            {
                Trace.TraceInformation(message);
            }
        }
    }
}
