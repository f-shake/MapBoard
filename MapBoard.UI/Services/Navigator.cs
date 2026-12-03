using MapBoard.Presentation.Services;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="INavigator"/> 的桌面实现：关掉现有主窗口与其它窗口，按已保存的设置重建一个主窗口。
    /// </summary>
    /// <remarks>
    /// 六步逻辑从 <c>SettingDialog.RestartMainWindow()</c> 原样搬来（设置页「应用并重启」「重启应用」）。
    /// 「设置对话框自己关掉」不在这里：它属于窗口集合适辑，会被下方的「关掉其它窗口」一并关掉；
    /// ViewModel 只负责调 <see cref="RestartMainWindowAsync"/>，不碰任何窗口。
    /// </remarks>
    public sealed class Navigator : INavigator
    {
        private readonly ISettingsService settings;
        private readonly WindowFactory windows;

        public Navigator(ISettingsService settings, WindowFactory windows)
        {
            this.settings = settings ?? throw new System.ArgumentNullException(nameof(settings));
            this.windows = windows ?? throw new System.ArgumentNullException(nameof(windows));
        }

        /// <inheritdoc />
        public Task RestartMainWindowAsync()
        {
            settings.Save();
            Application.Current.ShutdownMode = ShutdownMode.OnExplicitShutdown;
            (Application.Current.MainWindow as MainWindow)?.Close(true);
            foreach (Window window in Application.Current.Windows.Cast<Window>().ToList())
            {
                window.Close();
            }
            Application.Current.MainWindow = windows.CreateMainWindow();
            Application.Current.MainWindow.Show();
            Application.Current.ShutdownMode = ShutdownMode.OnLastWindowClose;
            return Task.CompletedTask;
        }

        /// <inheritdoc />
        /// <remarks>
        /// 桌面端的退出由窗口自己（关闭窗口即退出）负责，共享层不为它提供入口；
        /// 主动抛异常而不是静默成功，避免安卓的退出路径被误搬到桌面还“看起来能跑”。
        /// </remarks>
        public Task ExitAsync()
        {
            throw new System.NotSupportedException("桌面端不支持由服务退出应用");
        }
    }
}
