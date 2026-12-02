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
        /// <inheritdoc />
        public Task RestartMainWindowAsync()
        {
            Config.Instance.Save();
            Application.Current.ShutdownMode = ShutdownMode.OnExplicitShutdown;
            (Application.Current.MainWindow as MainWindow)?.Close(true);
            foreach (Window window in Application.Current.Windows.Cast<Window>().ToList())
            {
                window.Close();
            }
            Application.Current.MainWindow = new MainWindow();
            Application.Current.MainWindow.Show();
            Application.Current.ShutdownMode = ShutdownMode.OnLastWindowClose;
            return Task.CompletedTask;
        }
    }
}
