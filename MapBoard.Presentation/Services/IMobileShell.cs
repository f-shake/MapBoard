using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 页面外壳门面：侧栏开关、权限申请、轻提示。
    /// </summary>
    /// <remarks>
    /// 用来替掉 <c>MainPage.Current</c>：ViewModel 不该知道页面类型，但确实需要“把侧栏打开”“要定位权限”“弹一句提示”。
    /// 面板动画、视觉树、权限 API 全留在平台实现里，这里只承诺行为。
    /// 退出应用走 <see cref="INavigator.ExitAsync"/>，不重复放在这里。
    /// </remarks>
    public interface IMobileShell
    {
        /// <summary>
        /// 指定侧栏/浮条是否处于打开状态。
        /// </summary>
        bool IsPanelOpen(MobilePanel panel);

        /// <summary>
        /// 是否有任何“非独立”面板处于打开状态（返回键关闭面板用）。
        /// </summary>
        bool IsAnyTransientPanelOpen();

        /// <summary>
        /// 打开面板。打开另一个前会先关掉其它非独立面板。
        /// </summary>
        void OpenPanel(MobilePanel panel);

        /// <summary>
        /// 关闭面板。
        /// </summary>
        void ClosePanel(MobilePanel panel);

        /// <summary>
        /// 打开或关闭面板（按钮点击的开关语义）。
        /// </summary>
        void TogglePanel(MobilePanel panel);

        /// <summary>
        /// 关闭全部非独立面板。
        /// </summary>
        void CloseAllPanels();

        /// <summary>
        /// 申请定位权限。返回是否最终拿到权限；被永久拒绝时由实现负责引导到系统设置。
        /// </summary>
        Task<bool> RequestLocationPermissionAsync();

        /// <summary>
        /// 申请通知权限。返回是否拿到权限。
        /// </summary>
        Task<bool> RequestNotificationPermissionAsync();

        /// <summary>
        /// 显示一条轻提示（原生 Toast）。
        /// </summary>
        Task ShowToastAsync(string message);
    }

    /// <summary>
    /// 可开关的侧栏/浮条。
    /// </summary>
    public enum MobilePanel
    {
        Layers,
        Track,
        Ftp,
        BaseLayers,
        Import,
        TrackBar,
        EditBar,
        SearchResultBar
    }
}
