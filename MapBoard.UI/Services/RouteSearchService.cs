using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IRouteSearchService"/> 的桌面实现：转调 <see cref="ExtensionUtility"/> 的扩展方法。
    /// </summary>
    public sealed class RouteSearchService : IRouteSearchService
    {
        public IReadOnlyList<IRouteEngine> Engines => ExtensionUtility.RouteEngines;

        public Task<RouteInfo[]> SearchAsync(IRouteEngine engine, RouteType type, MapPoint origin, MapPoint destination)
        {
            return engine.SearchRouteAsync(type, origin, destination);
        }
    }
}
