using MapBoard.Presentation.Services;
using System.Threading.Tasks;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="INavigator"/> 的安卓实现。
    /// </summary>
    /// <remarks>
    /// 重启主窗口在移动端没有语义（页面由 Activity 管理），只保留退出。
    /// 退出必须走 <c>MainActivity.ExitApp</c>：只 finish Activity 会留下“进程活着、Activity 没了”的状态，
    /// 再次进入会撞上 “window already associated with an active Activity”。
    /// </remarks>
    public sealed class Navigator : INavigator
    {
        /// <inheritdoc />
        public Task RestartMainWindowAsync()
        {
            throw new System.NotSupportedException("安卓端不支持重启主窗口");
        }

        /// <inheritdoc />
        public Task ExitAsync()
        {
            return MainThread.InvokeOnMainThreadAsync(() =>
            {
                if (Platform.CurrentActivity is MainActivity activity)
                {
                    activity.ExitApp();
                }
                else
                {
                    Microsoft.Maui.Controls.Application.Current?.Quit();
                }
            });
        }
    }
}
