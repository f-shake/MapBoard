using MapBoard.Presentation.Services;
using MapBoard.Wpf.Dialog;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="INotificationService"/> 的桌面实现：转调 SnakeBar。
    /// </summary>
    public sealed class NotificationService : INotificationService
    {
        public Task ShowAsync(string text, NotificationLevel level = NotificationLevel.Info)
        {
            if (level == NotificationLevel.Error)
            {
                SnakeBar.ShowError(text);
            }
            else
            {
                SnakeBar.Show(text);
            }
            return Task.CompletedTask;
        }

        public Task ShowErrorAsync(string text)
        {
            SnakeBar.ShowError(text);
            return Task.CompletedTask;
        }
    }
}
