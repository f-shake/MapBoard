using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Common;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Panels
{
    /// <summary>
    /// 逆地理编码面板的状态与查询流程。
    /// </summary>
    public class ReGeoCodePanelViewModel : PanelViewModelBase
    {
        private readonly IReGeoCodeService reGeoService;
        private readonly IMapOverlayService overlay;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        /// <summary>
        /// 可选的搜索引擎（B11.1：原来 XAML 里用 x:Static 直接取静态集合）。
        /// </summary>
        public IReadOnlyList<IReGeoCodeEngine> Engines => reGeoService.Engines;
        private readonly Func<Location, MapPoint> toMapPoint;

        private Location point;
        private int radius = 1000;
        private LocationInfo searchResult;
        private PoiInfo selectedPoi;
        private IReGeoCodeEngine selectedReGeoCodeEngine;
        private bool isLocationDisplayStarted;

        public ReGeoCodePanelViewModel(
            IReGeoCodeService reGeoService,
            IMapOverlayService overlay,
            IDialogService dialog,
            ILoggerAdapter logger,
            Func<Location, MapPoint> toMapPoint,
            bool supportsMapPicking = true)
            : base(supportsMapPicking)
        {
            this.reGeoService = reGeoService ?? throw new ArgumentNullException(nameof(reGeoService));
            this.overlay = overlay ?? throw new ArgumentNullException(nameof(overlay));
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.logger = logger;
            // 构造地图点属于地图运行时对象操作，共享层不自己做，由 View 注入转换
            this.toMapPoint = toMapPoint ?? throw new ArgumentNullException(nameof(toMapPoint));
            selectedReGeoCodeEngine = reGeoService.Engines.Count > 0 ? reGeoService.Engines[0] : null;
        }

        /// <summary>
        /// 搜索点。
        /// </summary>
        public Location Point
        {
            get => point;
            set => SetProperty(ref point, value);
        }

        /// <summary>
        /// 搜索半径（米），限制在 1~3000。
        /// </summary>
        public int Radius
        {
            get => radius;
            set
            {
                // N6：原实现先钳制、最后又无条件赋回原值
                int clamped = value < 1 ? 1 : value > 3000 ? 3000 : value;
                SetProperty(ref radius, clamped);
            }
        }

        /// <summary>
        /// 查询结果。
        /// </summary>
        public LocationInfo SearchResult
        {
            get => searchResult;
            set => SetProperty(ref searchResult, value);
        }

        /// <summary>
        /// 选中的 POI。
        /// </summary>
        public PoiInfo SelectedPoi
        {
            get => selectedPoi;
            set
            {
                if (SetProperty(ref selectedPoi, value))
                {
                    overlay.SelectPoi(value);
                }
            }
        }

        /// <summary>
        /// 当前使用的逆地理编码引擎。
        /// </summary>
        public IReGeoCodeEngine SelectedReGeoCodeEngine
        {
            get => selectedReGeoCodeEngine;
            set => SetProperty(ref selectedReGeoCodeEngine, value);
        }

        /// <summary>
        /// 设备定位是否已启动（“设置为当前点”按钮据此启用）。
        /// </summary>
        public bool IsLocationDisplayStarted
        {
            get => isLocationDisplayStarted;
            set => SetProperty(ref isLocationDisplayStarted, value);
        }

        /// <summary>
        /// 把地图上取到的点设为搜索点。
        /// </summary>
        public void SetPoint(MapPoint mapPoint)
        {
            if (mapPoint == null)
            {
                return;
            }
            MapPoint projected = GeometryEngine.Project(mapPoint, SpatialReferences.Wgs84) as MapPoint;
            if (projected == null)
            {
                return;
            }
            Point = new Location(projected.X, projected.Y);
            overlay.ShowLocation(projected);
        }

        /// <summary>
        /// 把设备定位点设为搜索点。
        /// </summary>
        public void SetPointFromLocation(MapPoint mapLocation)
        {
            MapPoint projected = GeometryEngine.Project(mapLocation, SpatialReferences.Wgs84) as MapPoint;
            if (projected != null)
            {
                Point = new Location(projected.X, projected.Y);
            }
        }

        /// <summary>
        /// 文本框获得焦点时保证 <see cref="Point"/> 不为空，否则双向绑定写不进去。
        /// </summary>
        public void EnsurePoint()
        {
            Point ??= new Location();
        }

        /// <summary>
        /// 清除位置标记与 POI。
        /// </summary>
        public void Clear()
        {
            overlay.ClearLocation();
            overlay.ClearPois();
            SearchResult = null;
        }

        /// <summary>
        /// 执行查询。
        /// </summary>
        public async Task SearchAsync()
        {
            if (SelectedReGeoCodeEngine == null)
            {
                await dialog.ShowErrorAsync("没有选择任何POI搜索引擎");
                return;
            }
            if (Point == null || Point.Longitude * Point.Latitude == 0)
            {
                await dialog.ShowErrorAsync("请先设置点的经纬度");
                return;
            }
            try
            {
                SearchResult = await reGeoService.SearchAsync(SelectedReGeoCodeEngine, toMapPoint(Point), Radius);
                await overlay.ShowPoisAsync(SearchResult.Pois);
            }
            catch (Exception ex)
            {
                logger?.Error("搜索失败", ex);
                await dialog.ShowErrorAsync(ex, "搜索失败");
            }
        }
    }
}
