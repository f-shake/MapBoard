using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IReGeoCodeService"/> 的桌面实现：转调 <see cref="ExtensionUtility"/> 的扩展方法。
    /// </summary>
    public sealed class ReGeoCodeService : IReGeoCodeService
    {
        public IReadOnlyList<IReGeoCodeEngine> Engines => ExtensionUtility.ReGeoCodeEngines;

        public Task<LocationInfo> SearchAsync(IReGeoCodeEngine engine, MapPoint point, double radius)
        {
            return engine.SearchAsync(point, radius);
        }
    }
}
