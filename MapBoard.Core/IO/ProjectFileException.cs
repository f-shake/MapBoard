using System;
using System.IO;

namespace MapBoard.IO
{
    /// <summary>
    /// 工程文件（数据库、图层配置）在替换/损坏处理过程中失败时抛出的异常。
    /// <see cref="RolledBack"/> 告知 UI 是否已自动回滚到操作前的状态，由 UI 决定提示文案。
    /// </summary>
    public sealed class ProjectFileException : IOException
    {
        public ProjectFileException(string message, bool rolledBack, Exception innerException = null)
            : base(message, innerException)
        {
            RolledBack = rolledBack;
        }

        /// <summary>
        /// 是否已成功回滚到操作前的状态
        /// </summary>
        public bool RolledBack { get; }
    }
}
