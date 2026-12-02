using System;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 日志出口。共享层不直接依赖 log4net（它在桌面工程里），由宿主注入实现。
    /// </summary>
    public interface ILoggerAdapter
    {
        /// <summary>
        /// 记录一条普通信息。
        /// </summary>
        void Info(string message);

        /// <summary>
        /// 记录一条错误；异常可为空。
        /// </summary>
        void Error(string message, Exception exception = null);
    }
}
