using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using MapBoard.Mapping;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using MapBoard.UI.Services;
using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;

namespace MapBoard.UI.Extension
{
    /// <summary>
    /// POI搜索面板。状态与搜索流程在 <see cref="SearchPanelViewModel"/>；
    /// 这里只保留取视图范围、按钮防重入与 Enter 触发搜索这几处控件相关的代码。
    /// </summary>
    public partial class SearchPanel : ExtensionPanelBase
    {
        private readonly IPoiSearchService poiService;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        public SearchPanel()
        {
            poiService = AppServices.GetRequiredService<IPoiSearchService>();
            dialog = AppServices.GetRequiredService<IDialogService>();
            logger = AppServices.GetService<ILoggerAdapter>();
            InitializeComponent();
        }

        /// <summary>
        /// 面板的状态。
        /// </summary>
        public SearchPanelViewModel ViewModel { get; private set; }

        /// <inheritdoc />
        protected override void OnViewInitialized()
        {
            ViewModel = new SearchPanelViewModel(poiService, new OverlayService(MapView as IMapBoardGeoView), dialog, logger, SupportsMapPicking)
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
            };
            DataContext = ViewModel;
        }

        private void ClearSearchButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Clear();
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
                if (rbtnAround.IsChecked == true)
                {
                    MapPoint point = GeometryEngine.Project(
                        MapView.GetCurrentViewpoint(ViewpointType.CenterAndScale).TargetGeometry,
                        SpatialReferences.Wgs84) as MapPoint;
                    await ViewModel.SearchAroundAsync(point);
                }
                else
                {
                    Envelope rect = GeometryEngine.Project(
                        MapView.GetCurrentViewpoint(ViewpointType.BoundingGeometry).TargetGeometry,
                        SpatialReferences.Wgs84) as Envelope;
                    await ViewModel.SearchInRangeAsync(rect);
                }
            }
            catch (Exception ex)
            {
                // 原实现把“取视野 + 投影 + 搜索”整段包在 catch 里；搜索进了 VM 之后这段也要自己兜住，
                // Debug 构建没有全局异常处理，漏出去就是未处理异常
                App.Log.Error("搜索失败", ex);
                await dialog.ShowErrorAsync(ex, "搜索失败");
            }
            finally
            {
                button.IsEnabled = true;
            }
        }

        private void TextBox_PreviewKeyDown(object sender, KeyEventArgs e)
        {
            if (e.Key == Key.Enter)
            {
                btnSearch.RaiseEvent(new RoutedEventArgs(ButtonBase.ClickEvent));
            }
        }
    }
}
