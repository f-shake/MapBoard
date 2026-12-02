using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Mapping;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IMapOverlayService"/> 的桌面实现：按 <see cref="IMapBoardGeoView"/> 取叠加层。
    /// </summary>
    /// <remarks>
    /// 不直接持有 <see cref="OverlayHelper"/> 的原因：主窗口在构造期就把侧栏面板初始化了，
    /// 那时 <c>MainMapView.Overlay</c> 还没在 <c>LoadAsync</c> 里创建；持有视图、用到时再取，
    /// 才不会在 <c>new MainWindow()</c> 里抛空引用。
    /// </remarks>
    public sealed class OverlayService : IMapOverlayService
    {
        private readonly IMapBoardGeoView view;

        public OverlayService(IMapBoardGeoView view)
        {
            this.view = view ?? throw new ArgumentNullException(nameof(view));
        }

        private OverlayHelper Overlay => view.Overlay;

        public Task ShowPoisAsync(IEnumerable<PoiInfo> pois) => Overlay.ShowPois(pois);

        public void SelectPoi(PoiInfo poi) => Overlay.SelectPoi(poi);

        public void ClearPois() => Overlay.ClearPois();

        public Task ShowRoutesAsync(IEnumerable<RouteInfo> routes) => Overlay.ShowRoutes(routes);

        public void SelectRoute(RouteInfo route) => Overlay.SelectRoute(route);

        public void SelectStep(RouteStepInfo step) => Overlay.SelectStep(step);

        public void SetRouteOrigin(MapPoint point) => Overlay.SetRouteOrigin(point);

        public void SetRouteDestination(MapPoint point) => Overlay.SetRouteDestination(point);

        public void ClearRoutes() => Overlay.ClearRoutes();

        public void ShowLocation(MapPoint point) => Overlay.ShowLocation(point);

        public void ClearLocation() => Overlay.ClearLocation();
    }
}
