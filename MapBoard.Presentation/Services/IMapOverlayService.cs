using System.Collections.Generic;
using System.Threading.Tasks;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 地图叠加层：POI、路径、位置标记。
    /// </summary>
    /// <remarks>
    /// 叠加层实现在界面工程里（<c>OverlayHelper</c> 依赖 ArcGIS 的图形叠加层），
    /// 共享层只暴露这套接口，ViewModel 不需要知道它长什么样。
    /// </remarks>
    public interface IMapOverlayService
    {
        /// <summary>
        /// 显示 POI 并缩放到它们的范围。
        /// </summary>
        Task ShowPoisAsync(IEnumerable<PoiInfo> pois);

        /// <summary>
        /// 高亮一个 POI。
        /// </summary>
        void SelectPoi(PoiInfo poi);

        /// <summary>
        /// 清除 POI 叠加。
        /// </summary>
        void ClearPois();

        /// <summary>
        /// 显示路径规划结果。
        /// </summary>
        Task ShowRoutesAsync(IEnumerable<RouteInfo> routes);

        /// <summary>
        /// 选中一条路径。
        /// </summary>
        void SelectRoute(RouteInfo route);

        /// <summary>
        /// 选中路径中的一段。
        /// </summary>
        void SelectStep(RouteStepInfo step);

        /// <summary>
        /// 设置路径起点标记。
        /// </summary>
        void SetRouteOrigin(MapPoint point);

        /// <summary>
        /// 设置路径终点标记。
        /// </summary>
        void SetRouteDestination(MapPoint point);

        /// <summary>
        /// 清除路径叠加。
        /// </summary>
        void ClearRoutes();

        /// <summary>
        /// 显示位置标记。
        /// </summary>
        void ShowLocation(MapPoint point);

        /// <summary>
        /// 清除位置标记。
        /// </summary>
        void ClearLocation();
    }
}
