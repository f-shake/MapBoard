using CommunityToolkit.Maui.Alerts;
using MapBoard.Presentation.Services;
using System.Threading.Tasks;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="INotificationService"/> 的安卓实现：原生 Toast。
    /// </summary>
    /// <remarks>
    /// 只做“不需要用户确认”的反馈；需要确认的提示走 <see cref="DialogService"/>。
    /// Toast 必须在主线程显示，这里统一投递到主线程，调用方不必关心线程。
    /// </remarks>
    public sealed class NotificationService : INotificationService
    {
        /// <inheritdoc />
        public Task ShowAsync(string text, NotificationLevel level = NotificationLevel.Info)
        {
            if (string.IsNullOrEmpty(text))
            {
                return Task.CompletedTask;
            }
            return MainThread.InvokeOnMainThreadAsync(() => Toast.Make(text, CommunityToolkit.Maui.Core.ToastDuration.Short).Show());
        }

        /// <inheritdoc />
        public Task ShowErrorAsync(string text)
        {
            return ShowAsync(text, NotificationLevel.Error);
        }
    }
}
