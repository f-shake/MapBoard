using MapBoard.Logging;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// 桌面端的日志出口：共享层的 <see cref="ILoggerAdapter"/> 与 Model 层的 <see cref="ModelLogging"/> 都汇到 log4net。
    /// </summary>
    public sealed class AppLoggingAdapter : ILoggerAdapter
    {
        public void Info(string message)
        {
            AppLogging.LogInfo(message);
        }

        public void Error(string message, Exception exception = null)
        {
            AppLogging.LogError(message, exception);
        }
    }
}
