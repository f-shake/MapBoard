using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IPoiSearchService"/> 的桌面实现：转调 <see cref="ExtensionUtility"/> 的扩展方法。
    /// </summary>
    public sealed class PoiSearchService : IPoiSearchService
    {
        public IReadOnlyList<IPoiEngine> Engines => ExtensionUtility.PoiEngines;

        public Task<PoiInfo[]> SearchAroundAsync(IPoiEngine engine, string keyword, MapPoint center, double radius)
        {
            return engine.SearchAsync(keyword, center, radius);
        }

        public Task<PoiInfo[]> SearchInExtentAsync(IPoiEngine engine, string keyword, Envelope extent)
        {
            return engine.SearchAsync(keyword, extent);
        }
    }
}
