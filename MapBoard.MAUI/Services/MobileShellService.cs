using MapBoard.Presentation.Services;
using MapBoard.Views;
using Microsoft.Maui.Storage;
using System;
using System.Threading.Tasks;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="IMobileShell"/> 的安卓实现：把面板开关转发给主页面，权限申请与轻提示在这里完成。
    /// </summary>
    /// <remarks>
    /// 面板动画、视觉树都在 <see cref="MainPage"/> 里（视图职责），所以这里只在页面创建时挂上来，
    /// 之后按 <see cref="MobilePanel"/> 转发。ViewModel 因此不需要认识任何页面或视图类型。
    /// 权限申请用 MAUI 的 Permissions API；“永久拒绝”时引导到系统设置页，与旧实现一致。
    /// </remarks>
    public sealed class MobileShellService : IMobileShell
    {
        private readonly IDialogService dialogs;

        private readonly INotificationService notifications;

        private MainPage host;

        private bool ready;

        public MobileShellService(IDialogService dialogs, INotificationService notifications)
        {
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.notifications = notifications ?? throw new ArgumentNullException(nameof(notifications));
        }

        /// <summary>
        /// 由主页面在自己构造完成时挂上来。
        /// </summary>
        public void Attach(MainPage page)
        {
            host = page;
        }

        /// <summary>
        /// 页面首次加载完成、动画系统可用之后才允许开关面板。
        /// </summary>
        /// <remarks>
        /// 构造期地图一登记就会触发状态变化，此时页面还没挂到窗口上，做淡入/平移动画会抛
        /// “Unable to find IAnimationManager”；启动期的面板开关统一延后到 Loaded 之后。
        /// </remarks>
        public void MarkReady()
        {
            ready = true;
        }

        /// <summary>
        /// 页面卸载（Activity 重建）时暂停转发，等新窗口加载完成再 <see cref="MarkReady"/>。
        /// </summary>
        public void MarkNotReady()
        {
            ready = false;
        }

        private bool CanForward => host != null && ready;

        /// <inheritdoc />
        public bool IsPanelOpen(MobilePanel panel)
        {
            return CanForward && host.IsPanelOpen(ToViewType(panel));
        }

        /// <inheritdoc />
        public bool IsAnyTransientPanelOpen()
        {
            return CanForward && host.IsAnyNotStandalonePanelOpened();
        }

        /// <inheritdoc />
        public void OpenPanel(MobilePanel panel)
        {
            if (CanForward)
            {
                host.OpenPanel(ToViewType(panel));
            }
        }

        /// <inheritdoc />
        public void ClosePanel(MobilePanel panel)
        {
            if (CanForward)
            {
                host.ClosePanel(ToViewType(panel));
            }
        }

        /// <inheritdoc />
        public void TogglePanel(MobilePanel panel)
        {
            if (CanForward)
            {
                host.OpenOrClosePanel(ToViewType(panel));
            }
        }

        /// <inheritdoc />
        public void CloseAllPanels()
        {
            if (CanForward)
            {
                host.CloseAllPanel();
            }
        }

        /// <summary>
        /// 是否已经向系统申请过定位权限。用来区分“首次请求”（必须弹系统框）与“永久拒绝”（只能去设置）。
        /// </summary>
        private const string LocationPermissionRequestedKey = "LocationPermissionRequested";

        /// <inheritdoc />
        public async Task<bool> RequestLocationPermissionAsync()
        {
            // 先申请“始终允许”，再兜底申请“仅使用时允许”；与旧实现顺序一致
            if (!await EnsurePermissionAsync<Permissions.LocationAlways>(LocationPermissionRequestedKey))
            {
                return false;
            }
            return await EnsurePermissionAsync<Permissions.LocationWhenInUse>(LocationPermissionRequestedKey);
        }

        /// <summary>
        /// 申请单个权限：首次（以前没申请过）直接弹系统框；拒绝过一次的再问；
        /// 系统已经不再允许弹框（永久拒绝）时引导用户去设置页。
        /// </summary>
        private async Task<bool> EnsurePermissionAsync<T>(string requestedKey)
            where T : Permissions.BasePermission, new()
        {
            if (await Permissions.CheckStatusAsync<T>() == PermissionStatus.Granted)
            {
                return true;
            }

            bool requestedBefore = Preferences.Get(requestedKey, false);
            if (requestedBefore && !Permissions.ShouldShowRationale<T>())
            {
                await dialogs.ShowInfoAsync("需要权限", "该应用需要定位权限，否则无法正常工作");
                AppInfo.ShowSettingsUI();
                return false;
            }

            if (requestedBefore)
            {
                await dialogs.ShowInfoAsync("需要权限", "该应用需要定位权限，否则无法正常工作");
            }

            Preferences.Set(requestedKey, true);
            return await Permissions.RequestAsync<T>() == PermissionStatus.Granted;
        }

        /// <inheritdoc />
        public async Task<bool> RequestNotificationPermissionAsync()
        {
            if (await Permissions.CheckStatusAsync<MapBoard.Platforms.Android.AndroidNotificationPermission>() == PermissionStatus.Granted)
            {
                return true;
            }
            await dialogs.ShowInfoAsync("需要权限", "该应用需要通知权限，否则定位无法持续工作");
            await Permissions.RequestAsync<MapBoard.Platforms.Android.AndroidNotificationPermission>();
            return await Permissions.CheckStatusAsync<MapBoard.Platforms.Android.AndroidNotificationPermission>() == PermissionStatus.Granted;
        }

        /// <inheritdoc />
        public Task ShowToastAsync(string message)
        {
            return notifications.ShowAsync(message);
        }

        private static Type ToViewType(MobilePanel panel)
        {
            return panel switch
            {
                MobilePanel.Layers => typeof(LayerListView),
                MobilePanel.Track => typeof(TrackView),
                MobilePanel.Ftp => typeof(FtpView),
                MobilePanel.BaseLayers => typeof(BaseLayerView),
                MobilePanel.Import => typeof(ImportView),
                MobilePanel.TrackBar => typeof(TrackingBar),
                MobilePanel.EditBar => typeof(EditBar),
                MobilePanel.SearchResultBar => typeof(SearchResultBar),
                _ => throw new ArgumentOutOfRangeException(nameof(panel), panel, "未知的面板"),
            };
        }
    }
}
