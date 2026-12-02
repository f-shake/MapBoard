using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using MapBoard.UI.Dialog;
using MapBoard.UI.Services;
using MapBoard.Util;
using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using ArcMapView = Esri.ArcGISRuntime.UI.Controls.MapView;
using ContentDialogResult = iNKORE.UI.WPF.Modern.Controls.ContentDialogResult;

namespace MapBoard.UI.Extension
{
    /// <summary>
    /// 路线规划面板。状态与流程在 <see cref="RoutePanelViewModel"/>；
    /// 这里只保留地图选点、选择目标图层、按钮防重入与详情浮出层的关闭回调。
    /// </summary>
    public partial class RoutePanel : ExtensionPanelBase
    {
        private readonly IRouteSearchService routeService;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        public RoutePanel()
        {
            routeService = AppServices.GetRequiredService<IRouteSearchService>();
            dialog = AppServices.GetRequiredService<IDialogService>();
            logger = AppServices.GetService<ILoggerAdapter>();
            InitializeComponent();
            Loaded += RoutePanel_Loaded;
            Unloaded += RoutePanel_Unloaded;
        }

        /// <summary>
        /// 面板的状态。
        /// </summary>
        public RoutePanelViewModel ViewModel { get; private set; }

        /// <inheritdoc />
        protected override void OnViewInitialized()
        {
            MapLayerCollection layers = (MapView as IMapBoardGeoView)?.Layers;
            ViewModel = new RoutePanelViewModel(
                routeService,
                new OverlayService(MapView as IMapBoardGeoView),
                dialog,
                logger,
                layers,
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
        private void RoutePanel_Loaded(object sender, RoutedEventArgs e)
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

        private void RoutePanel_Unloaded(object sender, RoutedEventArgs e)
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

        private static bool IsOrigin(object sender)
        {
            return (sender as FrameworkElement)?.Tag?.ToString() == "1";
        }

        private async void ChoosePointButton_Click(object sender, RoutedEventArgs e)
        {
            MapPoint point = await GetPointAsync();
            ViewModel.SetPoint(point, IsOrigin(sender));
        }

        private void ClearSearchButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Clear();
        }

        private void Flyout_Closed(object sender, object e)
        {
            ViewModel.ClearStepSelection();
        }

        private async void ImportButton_Click(object sender, RoutedEventArgs e)
        {
            MapLayerCollection layers = (MapView as IMapBoardGeoView)?.Layers;
            SelectLayerDialog selectDialog = new SelectLayerDialog(
                layers,
                p => p.CanEdit && p.GeometryType is GeometryType.Point or GeometryType.Multipoint or GeometryType.Polyline,
                false);
            if (await selectDialog.ShowAsync() == ContentDialogResult.Primary
                && selectDialog.ViewModel.SelectedLayer is IMapLayerInfo layer)
            {
                await ViewModel.ImportAsync(layer);
            }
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
                ViewModel.SetPointFromLocation(mapView.LocationDisplay.MapLocation, IsOrigin(sender));
            }
            else
            {
                _ = dialog.ShowErrorAsync("不支持该地图");
            }
        }

        private void LocationTextBox_GotFocus(object sender, RoutedEventArgs e)
        {
            ViewModel.EnsurePoints();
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
                await ViewModel.SearchAsync((RouteType)(cbbType.SelectedIndex + 1));
            }
            finally
            {
                button.IsEnabled = true;
            }
        }
    }
}
