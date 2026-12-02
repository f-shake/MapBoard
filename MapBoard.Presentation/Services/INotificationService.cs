using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 轻量提示（桌面端的 SnakeBar），用于不需要用户确认的操作反馈。
    /// </summary>
    public interface INotificationService
    {
        /// <summary>
        /// 显示一条提示。
        /// </summary>
        Task ShowAsync(string text, NotificationLevel level = NotificationLevel.Info);

        /// <summary>
        /// 显示一条错误提示。
        /// </summary>
        Task ShowErrorAsync(string text);
    }

    /// <summary>
    /// 提示的级别。
    /// </summary>
    public enum NotificationLevel
    {
        Info,
        Success,
        Warning,
        Error
    }
}
