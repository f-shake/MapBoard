using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Common;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Panels
{
    /// <summary>
    /// 路径规划面板的状态与流程。
    /// </summary>
    /// <remarks>
    /// “导入到图层”里构造要素的部分在这里；选择目标图层仍由 View 弹 <c>SelectLayerDialog</c>，
    /// 因为那个对话框是界面工程的薄壳，共享层拿不到。
    /// </remarks>
    public class RoutePanelViewModel : PanelViewModelBase
    {
        private readonly IRouteSearchService routeService;
        private readonly IMapOverlayService overlay;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        /// <summary>
        /// 可选的搜索引擎（B11.1：原来 XAML 里用 x:Static 直接取静态集合）。
        /// </summary>
        public IReadOnlyList<IRouteEngine> Engines => routeService.Engines;
        private readonly MapLayerCollection layers;
        private readonly Func<Location, MapPoint> toMapPoint;

        private Location destination;
        private Location origin;
        private RouteInfo[] searchResult = Array.Empty<RouteInfo>();
        private RouteInfo selectedRoute;
        private IRouteEngine selectedRouteEngine;
        private RouteStepInfo selectedStep;
        private bool isLocationDisplayStarted;

        public RoutePanelViewModel(
            IRouteSearchService routeService,
            IMapOverlayService overlay,
            IDialogService dialog,
            ILoggerAdapter logger,
            MapLayerCollection layers,
            Func<Location, MapPoint> toMapPoint,
            bool supportsMapPicking = true)
            : base(supportsMapPicking)
        {
            this.routeService = routeService ?? throw new ArgumentNullException(nameof(routeService));
            this.overlay = overlay ?? throw new ArgumentNullException(nameof(overlay));
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.logger = logger;
            this.layers = layers;
            // 构造地图点属于地图运行时对象操作，共享层不自己做，由 View 注入转换
            this.toMapPoint = toMapPoint ?? throw new ArgumentNullException(nameof(toMapPoint));
            selectedRouteEngine = routeService.Engines.Count > 0 ? routeService.Engines[0] : null;
        }

        /// <summary>
        /// 目的地。
        /// </summary>
        public Location Destination
        {
            get => destination;
            set => SetProperty(ref destination, value);
        }

        /// <summary>
        /// 出发点。
        /// </summary>
        public Location Origin
        {
            get => origin;
            set => SetProperty(ref origin, value);
        }

        /// <summary>
        /// 搜索结果。
        /// </summary>
        public RouteInfo[] SearchResult
        {
            get => searchResult;
            set => SetProperty(ref searchResult, value);
        }

        /// <summary>
        /// 选中的某一条路线。
        /// </summary>
        public RouteInfo SelectedRoute
        {
            get => selectedRoute;
            set
            {
                if (SetProperty(ref selectedRoute, value))
                {
                    overlay.SelectRoute(value);
                }
            }
        }

        /// <summary>
        /// 当前使用的路径规划引擎。
        /// </summary>
        public IRouteEngine SelectedRouteEngine
        {
            get => selectedRouteEngine;
            set => SetProperty(ref selectedRouteEngine, value);
        }

        /// <summary>
        /// 选中的某一步骤。
        /// </summary>
        public RouteStepInfo SelectedStep
        {
            get => selectedStep;
            set
            {
                if (SetProperty(ref selectedStep, value))
                {
                    overlay.SelectStep(value);
                }
            }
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
        /// 把地图上取到的点设为起点或终点。
        /// </summary>
        public void SetPoint(MapPoint mapPoint, bool isOrigin)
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
            if (isOrigin)
            {
                Origin = new Location(projected.X, projected.Y);
                overlay.SetRouteOrigin(projected);
            }
            else
            {
                Destination = new Location(projected.X, projected.Y);
                overlay.SetRouteDestination(projected);
            }
        }

        /// <summary>
        /// 把设备定位点设为起点或终点。
        /// </summary>
        public void SetPointFromLocation(MapPoint mapLocation, bool isOrigin)
        {
            SetPoint(mapLocation, isOrigin);
        }

        /// <summary>
        /// 文本框获得焦点时保证起终点不为空。
        /// </summary>
        public void EnsurePoints()
        {
            Origin ??= new Location();
            Destination ??= new Location();
        }

        /// <summary>
        /// 清空搜索结果与路径叠加。
        /// </summary>
        public void Clear()
        {
            SearchResult = Array.Empty<RouteInfo>();
            overlay.ClearRoutes();
        }

        /// <summary>
        /// 详情浮出层关闭时取消步骤选择。
        /// </summary>
        public void ClearStepSelection()
        {
            selectedStep = null;
            OnPropertyChanged(nameof(SelectedStep));
            overlay.SelectStep(null);
        }

        /// <summary>
        /// 执行路径搜索。
        /// </summary>
        public async Task SearchAsync(RouteType type)
        {
            if (SelectedRouteEngine == null)
            {
                await dialog.ShowErrorAsync("没有选择任何POI搜索引擎");
                return;
            }
            if (Origin == null || Destination == null
                || Origin.Longitude * Origin.Latitude * Destination.Longitude * Destination.Latitude == 0)
            {
                await dialog.ShowErrorAsync("请先完全设置起点和终点的经纬度");
                return;
            }
            try
            {
                SearchResult = await routeService.SearchAsync(SelectedRouteEngine, type, toMapPoint(Origin), toMapPoint(Destination));
                await overlay.ShowRoutesAsync(SearchResult);
            }
            catch (Exception ex)
            {
                logger?.Error("搜索失败", ex);
                await dialog.ShowErrorAsync(ex, "搜索失败");
            }
        }

        /// <summary>
        /// 把当前选中的路径导入到指定图层。
        /// </summary>
        public async Task ImportAsync(IMapLayerInfo layer)
        {
            if (layer == null)
            {
                await dialog.ShowErrorAsync("未选择目标图层");
                return;
            }
            RouteInfo route = SelectedRoute;
            if (route == null)
            {
                await dialog.ShowErrorAsync("请先搜索并选择一条路径");
                return;
            }

            List<Feature> newFeatures = new List<Feature>();
            switch (layer.GeometryType)
            {
                case GeometryType.Point:
                    bool first = true;
                    foreach (RouteStepInfo step in route.Steps)
                    {
                        if (first)
                        {
                            first = false;
                            AddPointFeature(layer, step.Locations[0], newFeatures);
                        }
                        foreach (Location location in step.Locations.Skip(1))
                        {
                            AddPointFeature(layer, location, newFeatures);
                        }
                    }
                    break;

                case GeometryType.Polyline:
                    List<IEnumerable<MapPoint>> pointsCollection = new List<IEnumerable<MapPoint>>();
                    foreach (RouteStepInfo step in route.Steps)
                    {
                        pointsCollection.Add(step.Locations.Select(toMapPoint));
                    }
                    Feature polylineFeature = layer.CreateFeature();
                    polylineFeature.Geometry = new Polyline(pointsCollection);
                    newFeatures.Add(polylineFeature);
                    break;

                case GeometryType.Polygon:
                    await dialog.ShowErrorAsync("不支持导入到多边形图层");
                    return;

                case GeometryType.Multipoint:
                    foreach (RouteStepInfo step in route.Steps)
                    {
                        Feature multipointFeature = layer.CreateFeature();
                        multipointFeature.Geometry = new Multipoint(step.Locations.Select(toMapPoint));
                        newFeatures.Add(multipointFeature);
                    }
                    break;

                default:
                    throw new NotSupportedException();
            }

            if (newFeatures.Count > 0)
            {
                await layer.AddFeaturesAsync(newFeatures, FeaturesChangedSource.Import);
            }
            if (layers != null)
            {
                layers.Selected = layer;
            }
            if (!layer.LayerVisible)
            {
                layer.LayerVisible = true;
            }
        }

        private void AddPointFeature(IMapLayerInfo layer, Location location, List<Feature> features)
        {
            Feature feature = layer.CreateFeature();
            feature.Geometry = toMapPoint(location);
            features.Add(feature);
        }
    }
}
