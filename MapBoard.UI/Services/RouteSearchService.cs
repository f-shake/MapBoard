using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IRouteSearchService"/> 的桌面实现：转调 <see cref="ExtensionService"/>。
    /// </summary>
    public sealed class RouteSearchService : IRouteSearchService
    {
        private readonly ExtensionService extension;

        public RouteSearchService(ExtensionService extension)
        {
            this.extension = extension ?? throw new ArgumentNullException(nameof(extension));
        }

        public IReadOnlyList<IRouteEngine> Engines => extension.RouteEngines;

        public Task<RouteInfo[]> SearchAsync(IRouteEngine engine, RouteType type, MapPoint origin, MapPoint destination)
        {
            return extension.SearchRouteAsync(engine, type, origin, destination);
        }
    }
}
