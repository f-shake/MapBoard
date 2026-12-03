using MapBoard.IO;
using MapBoard.Model;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services;
using MapBoard.Services.Menus;
using MapBoard.Views.Dialogs;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Views
{
    public partial class MainPage : ContentPage
    {
        public const int AnimationDurationMs = 250;

        /// <summary>
        /// 启动编排只跑一次：Activity 重建会再次触发 Loaded。
        /// </summary>
        private bool initializeStarted;

        /// <summary>
        /// 侧栏与浮条的基础内边距，安全区四边在此基础上叠加。
        /// </summary>
        private const double PanelPaddingBase = 4;

        /// <summary>
        /// 平板/横屏浮动底栏离屏幕边缘的固定距离，安全区的右、下再叠加。
        /// </summary>
        private const double FloatingBottomBarMargin = 16;

        /// <summary>
        /// 浮动底栏每个按钮占的宽度。
        /// </summary>
        private const double BottomBarButtonWidth = 60;

        /// <summary>
        /// 屏幕圆角的额外左右余量（dp）。
        /// </summary>
        /// <remarks>
        /// 圆角不属于系统栏 inset，取不到数值；B10.1 遗留项要求给左右再留一点余量，
        /// 让贴边的侧栏在圆角屏幕上不被裁到。取 8dp 是保守值，正方形屏幕上只是多一点边距。
        /// </remarks>
        private const double ScreenCornerMargin = 8;

        private readonly MainPageViewModel viewModel;

        private readonly MobileShellService shell;

        private readonly ISafeAreaService safeArea;

        private readonly IMapViewAccessor mapViewAccessor;

        private readonly IMenuService menuService;

        private readonly IDialogService dialogs;

        private readonly INotificationService notifications;

        private readonly IMobileSettingsService settings;

        private readonly IFolderPaths folderPaths;

        private readonly ITrackService trackService;

        private SidePanelInfo[] sidePanels;
        private readonly Microsoft.Maui.Controls.Grid[] safeAreaContainers;
        private readonly bool isTabletLayout;

        private Dictionary<Type, SidePanelInfo> type2SidePanels;

        /// <summary>
        /// 主页面。页面由容器解析，依赖全部构造注入；XAML 里的子视图无参构造，由这里注入 VM 与地图/菜单服务。
        /// </summary>
        public MainPage(
            MainPageViewModel viewModel,
            MobileShellService shell,
            ISafeAreaService safeArea,
            IMapViewAccessor mapViewAccessor,
            IMenuService menuService,
            IDialogService dialogs,
            INotificationService notifications,
            IMobileSettingsService settings,
            IFolderPaths folderPaths,
            ITrackService trackServiceArg,
            BaseLayerViewModel baseLayerViewModel,
            FtpViewModel ftpViewModel,
            ImportViewModel importViewModel,
            LayerViewModel layerViewModel,
            TrackingBarViewModel trackingBarViewModel,
            TrackViewModel trackViewModel)
        {
            this.viewModel = viewModel ?? throw new ArgumentNullException(nameof(viewModel));
            this.shell = shell ?? throw new ArgumentNullException(nameof(shell));
            this.safeArea = safeArea ?? throw new ArgumentNullException(nameof(safeArea));
            this.mapViewAccessor = mapViewAccessor ?? throw new ArgumentNullException(nameof(mapViewAccessor));
            this.menuService = menuService ?? throw new ArgumentNullException(nameof(menuService));
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.notifications = notifications ?? throw new ArgumentNullException(nameof(notifications));
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.folderPaths = folderPaths ?? throw new ArgumentNullException(nameof(folderPaths));
            this.trackService = trackServiceArg ?? throw new ArgumentNullException(nameof(trackServiceArg));

            InitializeComponent();

            // 面板表必须先建好：地图视图一登记就会触发状态变化，状态变化可能马上要求开关浮条
            InitializeSidePanels();

            // 页面服务挂到页面外壳上，ViewModel 通过 IMobileShell 开关侧栏、申请权限
            shell.Attach(this);

            // 地图视图登记到访问点，供平台层（轨迹服务、退出保存、Activity）取用
            mapViewAccessor.Set(map.MapView);
            map.Initialize(safeArea, menuService);
            map.MapView.MapLoaded += Current_MapLoaded;

            // 先给子视图各自的 VM，最后再给页面设 BindingContext：
            // 否则子视图会短暂继承“页面 VM”，那些属性在页面 VM 上不存在，绑定失败会被记进启动窗口。
            InjectChildViews(baseLayerViewModel, ftpViewModel, importViewModel, layerViewModel, trackingBarViewModel, trackViewModel);
            BindingContext = this.viewModel;

            //所有侧栏与浮条的容器都由安全区统一给内边距，不再共用一个会被状态栏改写的资源
            safeAreaContainers = [cTrack, cSearch, cEdit, track, ftp, layer, baseLayer, import];
            SubscribeServices();
            Unloaded += MainPage_Unloaded;

            //大屏设备，底部操作栏在右下角悬浮
            isTabletLayout = DeviceInfo.Idiom != DeviceIdiom.Phone;
            if (isTabletLayout)
            {
                ApplyTabletBottomBarLayout();
            }
            ApplySafeArea();

            map.MapView.GeoViewTapped += (s, e) => CloseAllPanel();

            TileCacheDbContextPool.Initialize(folderPaths.CachePath);
            TileCacheDbContext.InitializeAsync().Wait();
        }

        /// <summary>
        /// 把 ViewModel 与地图/菜单服务注入 XAML 里声明的子视图。
        /// </summary>
        private void InjectChildViews(
            BaseLayerViewModel baseLayerViewModel,
            FtpViewModel ftpViewModel,
            ImportViewModel importViewModel,
            LayerViewModel layerViewModel,
            TrackingBarViewModel trackingBarViewModel,
            TrackViewModel trackViewModel)
        {
            MainMapView mapView = map.MapView;

            baseLayerView.BindingContext = baseLayerViewModel;
            baseLayerView.MapView = mapView;

            ftpView.BindingContext = ftpViewModel;
            // 框架实例化的子视图不能构造注入，由宿主把目录集合转交过去（B11 起既有的做法）
            ftpView.StoragePaths = folderPaths;

            importView.BindingContext = importViewModel;
            importView.MapView = mapView;

            layerView.BindingContext = layerViewModel;
            layerView.MapView = mapView;
            layerView.MenuService = menuService;

            tbar.BindingContext = trackingBarViewModel;

            trackView.BindingContext = trackViewModel;
            trackView.MapView = mapView;
            trackView.MenuService = menuService;

            ebar.MapView = mapView;
            ebar.Dialogs = dialogs;
            ebar.MenuService = menuService;

            sbar.MapView = mapView;
        }

        /// <summary>
        /// 平板/横屏时把底部工具栏从整条底栏挪到地图右下角悬浮。
        /// </summary>
        private void ApplyTabletBottomBarLayout()
        {
            grdMain.RowDefinitions.RemoveAt(grdMain.RowDefinitions.Count - 1);
            Microsoft.Maui.Controls.Grid.SetRow(bdBottom, Microsoft.Maui.Controls.Grid.GetRow(bdBottom) - 1);
            bdBottom.HorizontalOptions = LayoutOptions.End;
            bdBottom.VerticalOptions = LayoutOptions.End;
            bdBottom.WidthRequest = (bdBottom.Content as Microsoft.Maui.Controls.Grid).Children.Count * BottomBarButtonWidth;
            bdBottom.StrokeShape = new Microsoft.Maui.Controls.Shapes.RoundRectangle() { CornerRadius = new CornerRadius(8), Shadow = null };
        }

        /// <summary>
        /// 按当前安全区刷新侧栏留白与底部工具栏边距，旋转、分屏后由 <see cref="ISafeAreaService.Changed"/> 触发。
        /// </summary>
        /// <remarks>
        /// 四边都由这里显式补：B10.2 只补了上/下/右，横屏挖孔的左侧是靠 MAUI 给内层 Layout 自动加的内边距让开的（D85），
        /// B11 把挖孔也读进安全区后，这里按四边各补一次，不再依赖隐式行为。
        /// </remarks>
        private void ApplySafeArea()
        {
            SafeAreaInsets insets = safeArea.Insets;
            // 手机布局的侧栏止于底部工具栏上方，底边由工具栏避让；平板布局的底栏浮在地图上、侧栏铺到屏幕底，
            // 这时侧栏自己要按 insets.Bottom 让开导航条/手势区。
            double bottomPadding = isTabletLayout ? PanelPaddingBase + insets.Bottom : PanelPaddingBase;
            var padding = new Thickness(
                PanelPaddingBase + insets.Left + ScreenCornerMargin,
                PanelPaddingBase + insets.Top,
                PanelPaddingBase + insets.Right + ScreenCornerMargin,
                bottomPadding);
            foreach (var container in safeAreaContainers)
            {
                container.Padding = padding;
            }

            if (isTabletLayout)
            {
                //底部工具栏浮在地图上，四边再让开安全区
                bdBottom.Margin = new Thickness(
                    FloatingBottomBarMargin + insets.Left + ScreenCornerMargin,
                    FloatingBottomBarMargin,
                    FloatingBottomBarMargin + insets.Right + ScreenCornerMargin,
                    FloatingBottomBarMargin + insets.Bottom);
            }
            else
            {
                //整条底栏落在导航条上方
                bdBottom.Padding = new Thickness(insets.Left + ScreenCornerMargin, 0, insets.Right + ScreenCornerMargin, insets.Bottom);
            }
        }

        private void SafeArea_Changed(object sender, SafeAreaInsets e)
        {
            ApplySafeArea();
        }

        /// <summary>
        /// 挂上页面依赖的服务事件。构造期挂一次；Activity 重建时 <see cref="MainPage_Unloaded"/> 会退订，
        /// <see cref="ContentPage_Loaded"/> 负责重新挂上。
        /// </summary>
        private void SubscribeServices()
        {
            safeArea.Changed -= SafeArea_Changed;
            safeArea.Changed += SafeArea_Changed;
            settings.PropertyChanged -= Settings_PropertyChanged;
            settings.PropertyChanged += Settings_PropertyChanged;
            trackService.RunningChanged -= Track_RunningChanged;
            trackService.RunningChanged += Track_RunningChanged;
        }

        private void UnsubscribeServices()
        {
            safeArea.Changed -= SafeArea_Changed;
            settings.PropertyChanged -= Settings_PropertyChanged;
            trackService.RunningChanged -= Track_RunningChanged;
        }

        private void MainPage_Unloaded(object sender, EventArgs e)
        {
            // 面板动画要等页面重新挂到窗口上才能做，卸载期间不允许壳层转发开关
            UnsubscribeServices();
            shell.MarkNotReady();
        }

        public void CloseAllPanel()
        {
            if (sidePanels == null)
            {
                return;
            }
            if (sidePanels.Any(p => p.IsOpened && !p.Standalone))
            {
                foreach (var panel in sidePanels.Where(p => p.IsOpened && !p.Standalone))
                {
                    ClosePanel(panel.Type);
                    panel.IsOpened = false;
                }
            }
        }

        /// <summary>
        /// 按视图类型关闭面板（供 <see cref="IMobileShell"/> 转发）。
        /// </summary>
        public void ClosePanel(Type type)
        {
            if (type2SidePanels == null)
            {
                return;
            }
            if (type2SidePanels.TryGetValue(type, out SidePanelInfo panel))
            {
                ClosePanelCore(panel);
            }
        }

        public bool IsAnyNotStandalonePanelOpened()
        {
            if (type2SidePanels == null)
            {
                return false;
            }
            return type2SidePanels.Values.Where(p => !p.Standalone).Any(p => p.IsOpened);
        }

        /// <summary>
        /// 指定面板是否打开（供 <see cref="IMobileShell"/> 转发）。
        /// </summary>
        public bool IsPanelOpen(Type type)
        {
            if (type2SidePanels == null)
            {
                return false;
            }
            return type2SidePanels.TryGetValue(type, out SidePanelInfo panel) && panel.IsOpened;
        }

        /// <summary>
        /// 按视图类型打开面板（供 <see cref="IMobileShell"/> 转发）。
        /// </summary>
        public void OpenPanel(Type type)
        {
            if (type2SidePanels == null)
            {
                return;
            }
            if (!type2SidePanels.TryGetValue(type, out SidePanelInfo panel))
            {
                return;
            }
            CloseAllPanel();
            panel.Content.OnPanelOpening();
            panel.IsOpened = true;
            Task<bool> task;
            if (panel.Length > 0)
            {
                task = panel.Container.TranslateTo(0, 0);
            }
            else
            {
                panel.Container.Opacity = 0;
                panel.Container.IsVisible = true;
                task = panel.Container.FadeTo(1);
            }

            _ = FinishOpenPanelAsync(panel, task);
        }

        private async Task FinishOpenPanelAsync(SidePanelInfo panel, Task<bool> task)
        {
            await task;
            //上面的await执行完毕的时候，其实还没有完全展开
            await Task.Delay(50);
            panel.Content.OnPanelOpened();
        }

        /// <summary>
        /// 打开或关闭面板（供 <see cref="IMobileShell"/> 转发）。
        /// </summary>
        public void OpenOrClosePanel(Type type)
        {
            if (IsPanelOpen(type))
            {
                ClosePanel(type);
            }
            else
            {
                OpenPanel(type);
            }
        }

        private async void AddGeometryButton_Clicked(object sender, EventArgs e)
        {
            if (map.MapView.CurrentStatus is not MapViewStatus.Ready)
            {
                return;
            }
            CloseAllPanel();
            var layers = map.MapView.Layers
                .OfType<IMapLayerInfo>()
                .Where(p => p.LayerVisible)
                .Where(p => p.CanEdit)
                .Select(p => new PopupMenuItem(p.Name) { Tag = p })
                .ToList();
            if (layers.Count == 0)
            {
                await notifications.ShowAsync("不存在任何可见可编辑图层");
                return;
            }
            var result = await menuService.ShowMenuAsync(sender as View, layers);
            if (result >= 0)
            {
                map.MapView.Editor.StartDraw(layers[result].Tag as IMapLayerInfo);
            }
        }

        private async void ContentPage_Loaded(object sender, EventArgs e)
        {
            if (Window != null)
            {
                Window.Title = "地图画板";
            }

            // Activity 重建会再次触发 Loaded：退订过的服务事件重新挂上，安全区按当前值再刷一次
            SubscribeServices();
            ApplySafeArea();
            InitializeFromConfigs();
            AttachSearchOverlay();
            shell.MarkReady();
            if (trackService.IsRunning)
            {
                shell.OpenPanel(MobilePanel.TrackBar);
            }

            if (!initializeStarted)
            {
                initializeStarted = true;
                await viewModel.InitializeAsync();

                // 启动窗口到此结束：之后产生的绑定失败归到核心流程那一段
                MapBoard.Diagnostics.BindingFailureCollector.Dump("startup");
            }
        }

        private void Current_MapLoaded(object sender, EventArgs e)
        {
            AttachSearchOverlay();
        }

        /// <summary>
        /// 挂上搜索叠加层的结果变化事件。叠加层在地图加载后才创建，所以构造期不能订阅。
        /// </summary>
        private void AttachSearchOverlay()
        {
            if (map.MapView.SearchOverlay == null)
            {
                return;
            }
            map.MapView.SearchOverlay.SearchResultDisplayChanged -= SearchOverlay_SearchResultDisplayChanged;
            map.MapView.SearchOverlay.SearchResultDisplayChanged += SearchOverlay_SearchResultDisplayChanged;
        }

        private void FtpTapGestureRecognizer_Tapped(object sender, TappedEventArgs e)
        {
            shell.TogglePanel(MobilePanel.Ftp);
        }
        private void ImportButton_Clicked(object sender, EventArgs e)
        {
            shell.TogglePanel(MobilePanel.Import);
        }

        private void InitializeFromConfigs()
        {
            SetScreenAlwaysOn(settings.ScreenAlwaysOn);
        }

        private void Settings_PropertyChanged(object sender, System.ComponentModel.PropertyChangedEventArgs e)
        {
            if (e.PropertyName is nameof(IMobileSettingsService.ScreenAlwaysOn) or "")
            {
                SetScreenAlwaysOn(settings.ScreenAlwaysOn);
            }
        }

        private void SetScreenAlwaysOn(bool on)
        {
#if ANDROID
            var window = Platform.CurrentActivity?.Window;
            if (window == null)
            {
                return;
            }
            if (on)
            {
                window.AddFlags(Android.Views.WindowManagerFlags.KeepScreenOn);
            }
            else
            {
                window.ClearFlags(Android.Views.WindowManagerFlags.KeepScreenOn);
            }
#endif
        }

        private void InitializeSidePanels()
        {
            sidePanels =
            [
                new SidePanelInfo(layer, layerView),
                new SidePanelInfo(track, trackView),
                new SidePanelInfo(ftp, ftpView),
                new SidePanelInfo(baseLayer, baseLayerView),
                new SidePanelInfo(import, importView),
                new SidePanelInfo(cTrack, tbar),
                new SidePanelInfo(cEdit, ebar),
                new SidePanelInfo(cSearch, sbar)
            ];
            type2SidePanels = sidePanels.ToDictionary(p => p.Type);

            foreach (var panel in sidePanels)
            {
                int length = panel.Length;
                if (length == 0)
                {
                    continue;
                }
                switch (panel.Direction)
                {
                    case SwipeDirection.Right:
                        panel.Container.WidthRequest = length;
                        panel.Container.TranslationX = length;
                        break;
                    case SwipeDirection.Left:
                        panel.Container.WidthRequest = length;
                        panel.Container.TranslationX = -length;
                        break;
                    case SwipeDirection.Up:
                        panel.Container.HeightRequest = length;
                        panel.Container.TranslationY = -length;
                        break;
                    case SwipeDirection.Down:
                        panel.Container.HeightRequest = length;
                        panel.Container.TranslationY = length;
                        break;
                    default:
                        break;
                }
            }
        }

        private void LayerButton_Click(object sender, EventArgs e)
        {
            if (map.MapView.CurrentStatus == MapViewStatus.Ready)
            {
                shell.TogglePanel(MobilePanel.Layers);
            }
        }

        private async void MenuButton_Clicked(object sender, EventArgs e)
        {
            var items = viewModel.MainMenuItems
                .Select(p => new PopupMenuItem(p))
                .ToList();
            var index = await menuService.ShowMenuAsync(sender as View, items);
            if (index < 0)
            {
                return;
            }
            if (index == 2)
            {
                await SettingView.ShowAsync();
                return;
            }
            await viewModel.HandleMainMenuAsync(index);
        }

        private async void MeterButton_Clicked(object sender, EventArgs e)
        {
            var items = viewModel.MeterMenuItems
                .Select(p => new PopupMenuItem(p))
                .ToList();
            var index = await menuService.ShowMenuAsync(sender as View, items);
            if (index >= 0)
            {
                await viewModel.HandleMeterMenuAsync(index);
            }
        }

        private void SearchOverlay_SearchResultDisplayChanged(object sender, SearchOverlayHelper.SearchResultDisplayChangedEventArgs e)
        {
            if (e.IsVisible)
            {
                shell.OpenPanel(MobilePanel.SearchResultBar);
            }
            else
            {
                shell.ClosePanel(MobilePanel.SearchResultBar);
            }
        }
        private void SetBaseLayersTapGestureRecognizer_Tapped(object sender, TappedEventArgs e)
        {
            shell.OpenPanel(MobilePanel.BaseLayers);
        }

        private void TrackButton_Clicked(object sender, EventArgs e)
        {
            shell.TogglePanel(MobilePanel.Track);
        }

        private void Track_RunningChanged(object sender, EventArgs e)
        {
            // 轨迹浮条的开关由 MainPageViewModel 驱动 shell；这里只处理不需要 VM 的边界情况
            if (!trackService.IsRunning && shell.IsPanelOpen(MobilePanel.TrackBar))
            {
                shell.ClosePanel(MobilePanel.TrackBar);
            }
        }

        private async void ZoomToLayerButton_Click(object sender, EventArgs e)
        {
            var targets = viewModel.GetZoomTargets();
            if (targets.Count == 0)
            {
                return;
            }
            var items = targets.Select(p => new PopupMenuItem(p)).ToList();
            var result = await menuService.ShowMenuAsync(sender as View, items, "缩放到图层");
            if (result >= 0)
            {
                await viewModel.ZoomToTargetAsync(result);
            }
        }

        /// <summary>
        /// 关闭面板（核心实现）。打开时用的类型在 <see cref="type2SidePanels"/> 里。
        /// </summary>
        private void ClosePanelCore(SidePanelInfo panel)
        {
            if (!panel.IsOpened)
            {
                // 已经关着就不再启动关闭动画：淡出动画被中止时，它的延续回调仍会把 IsVisible 置 false，
                // 可能把“刚刚打开”的同一个面板重新藏起来（B11 阶段四在轨迹浮条上实测到）。
                return;
            }
            if (panel.Length == 0)
            {
                panel.Container.FadeTo(0).ContinueWith(t =>
                {
                    MainThread.BeginInvokeOnMainThread(() =>
                    {
                        panel.Container.IsVisible = false;
                    });
                });
            }
            else
            {
                switch (panel.Direction)
                {
                    case SwipeDirection.Right:
                        panel.Container.TranslateTo(panel.Length, 0);
                        break;
                    case SwipeDirection.Left:
                        panel.Container.TranslateTo(-panel.Length, 0);
                        break;
                    case SwipeDirection.Up:
                        panel.Container.TranslateTo(0, -panel.Length);
                        break;
                    case SwipeDirection.Down:
                        panel.Container.TranslateTo(0, panel.Length);
                        break;
                }
            }
            panel.IsOpened = false;
            if (panel.Content is ISidePanel sidePanel)
            {
                sidePanel.OnPanelClosed();
            }
        }
    }
}
