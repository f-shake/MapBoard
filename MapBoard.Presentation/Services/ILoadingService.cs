using System;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 长耗时操作的遮罩（桌面端的 ProgressRingOverlay）。
    /// </summary>
    /// <remarks>
    /// 用 <see cref="IDisposable"/> 表达“进入→退出”，避免调用方在异常路径上漏掉隐藏遮罩。
    /// 遮罩按引用计数管理：嵌套 Begin 时最外层 Dispose 才真正隐藏。
    /// </remarks>
    public interface ILoadingService
    {
        /// <summary>
        /// 显示遮罩，返回的对象 Dispose 时隐藏。
        /// </summary>
        /// <param name="message">遮罩上的文案，可为空。</param>
        IDisposable Begin(string message = null);
    }
}
