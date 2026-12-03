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
    /// <see cref="IPoiSearchService"/> 的桌面实现：转调 <see cref="ExtensionService"/>。
    /// </summary>
    public sealed class PoiSearchService : IPoiSearchService
    {
        private readonly ExtensionService extension;

        public PoiSearchService(ExtensionService extension)
        {
            this.extension = extension ?? throw new ArgumentNullException(nameof(extension));
        }

        public IReadOnlyList<IPoiEngine> Engines => extension.PoiEngines;

        public Task<PoiInfo[]> SearchAroundAsync(IPoiEngine engine, string keyword, MapPoint center, double radius)
        {
            return extension.SearchAsync(engine, keyword, center, radius);
        }

        public Task<PoiInfo[]> SearchInExtentAsync(IPoiEngine engine, string keyword, Envelope extent)
        {
            return extension.SearchAsync(engine, keyword, extent);
        }
    }
}
