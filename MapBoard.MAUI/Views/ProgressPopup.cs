namespace MapBoard.Views
{
    /// <summary>
    /// 长任务提示的对外门面。
    /// </summary>
    /// <remarks>
    /// 实现已经换成 Android 原生的不可取消对话框（见 <see cref="Services.NativeBusyIndicator"/>），
    /// 这里保留 <c>Show</c> / <c>Close</c> 的形状，是为了让散落在 11 个调用点的代码一行都不用改。
    /// </remarks>
    public sealed class ProgressPopup
    {
        /// <summary>
        /// 显示提示并返回句柄，调用方做完事再 <see cref="Close"/>。
        /// </summary>
        public static ProgressPopup Show(string message)
        {
            var popup = new ProgressPopup();
            Services.NativeBusyIndicator.Instance.Show(message);
            return popup;
        }

        public void Close()
        {
            Services.NativeBusyIndicator.Instance.Close();
        }
    }
}
