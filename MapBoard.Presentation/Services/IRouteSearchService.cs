using System.Collections.Generic;
using System.Threading.Tasks;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 路径规划。
    /// </summary>
    public interface IRouteSearchService
    {
        /// <summary>
        /// 已加载的路径规划引擎。
        /// </summary>
        IReadOnlyList<IRouteEngine> Engines { get; }

        /// <summary>
        /// 按起终点与出行方式搜索路径。
        /// </summary>
        Task<RouteInfo[]> SearchAsync(IRouteEngine engine, RouteType type, MapPoint origin, MapPoint destination);
    }
}
