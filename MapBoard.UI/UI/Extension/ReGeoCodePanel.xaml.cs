using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using MapBoard.UI.Services;
using MapBoard.Util;
using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using ArcMapView = Esri.ArcGISRuntime.UI.Controls.MapView;

namespace MapBoard.UI.Extension
{
    /// <summary>
    /// 地理逆编码面板。状态与查询流程在 <see cref="ReGeoCodePanelViewModel"/>；
    /// 这里只保留地图选点、设备定位取值与按钮防重入。
    /// </summary>
    public partial class ReGeoCodePanel : ExtensionPanelBase
    {
        private readonly IReGeoCodeService reGeoService;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        public ReGeoCodePanel()
        {
            reGeoService = AppServices.GetRequiredService<IReGeoCodeService>();
            dialog = AppServices.GetRequiredService<IDialogService>();
            logger = AppServices.GetService<ILoggerAdapter>();
            InitializeComponent();
            Loaded += ReGeoCodePanel_Loaded;
            Unloaded += ReGeoCodePanel_Unloaded;
        }

        /// <summary>
        /// 面板的状态。
        /// </summary>
        public ReGeoCodePanelViewModel ViewModel { get; private set; }

        /// <inheritdoc />
        protected override void OnViewInitialized()
        {
            ViewModel = new ReGeoCodePanelViewModel(
                reGeoService,
                new OverlayService(MapView as IMapBoardGeoView),
                dialog,
                logger,
                p => p.ToMapPoint(),
                SupportsMapPicking)
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
            };
            DataContext = ViewModel;
            SubscribeLocationDisplay();
        }

        /// <summary>
        /// 侧栏切 Tab 时内容会先 Unloaded 再 Loaded，而 Initialize 只调一次——
        /// 所以在 Loaded 里重新订阅（先退订再订阅，保证幂等）。
        /// </summary>
        private void ReGeoCodePanel_Loaded(object sender, RoutedEventArgs e)
        {
            SubscribeLocationDisplay();
        }

        private void SubscribeLocationDisplay()
        {
            if (ViewModel == null)
            {
                return;
            }
            if (MapView is ArcMapView mapView && mapView.LocationDisplay != null)
            {
                ViewModel.IsLocationDisplayStarted = mapView.LocationDisplay.Started;
                mapView.LocationDisplay.PropertyChanged -= LocationDisplay_PropertyChanged;
                mapView.LocationDisplay.PropertyChanged += LocationDisplay_PropertyChanged;
            }
        }

        private void ReGeoCodePanel_Unloaded(object sender, RoutedEventArgs e)
        {
            if (MapView is ArcMapView mapView && mapView.LocationDisplay != null)
            {
                mapView.LocationDisplay.PropertyChanged -= LocationDisplay_PropertyChanged;
            }
        }

        private void LocationDisplay_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (MapView is ArcMapView mapView && mapView.LocationDisplay != null)
            {
                ViewModel.IsLocationDisplayStarted = mapView.LocationDisplay.Started;
            }
        }

        private async void ChoosePointButton_Click(object sender, RoutedEventArgs e)
        {
            MapPoint point = await GetPointAsync();
            ViewModel.SetPoint(point);
        }

        private void ClearSearchButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Clear();
        }

        private void LocationPointButton_Click(object sender, RoutedEventArgs e)
        {
            if (MapView is ArcMapView mapView)
            {
                if (mapView.LocationDisplay.Location == null)
                {
                    _ = dialog.ShowErrorAsync("目前还未成功定位");
                    return;
                }
                ViewModel.SetPointFromLocation(mapView.LocationDisplay.MapLocation);
            }
            else
            {
                _ = dialog.ShowErrorAsync("不支持该地图");
            }
        }

        private void LocationTextBox_GotFocus(object sender, RoutedEventArgs e)
        {
            ViewModel.EnsurePoint();
        }

        private async void SearchButton_Click(object sender, RoutedEventArgs e)
        {
            if (sender is not Button button || !button.IsEnabled)
            {
                return;
            }
            try
            {
                button.IsEnabled = false;
                await ViewModel.SearchAsync();
            }
            finally
            {
                button.IsEnabled = true;
            }
        }
    }
}
