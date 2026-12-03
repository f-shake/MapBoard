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
    /// <see cref="IReGeoCodeService"/> 的桌面实现：转调 <see cref="ExtensionService"/>。
    /// </summary>
    public sealed class ReGeoCodeService : IReGeoCodeService
    {
        private readonly ExtensionService extension;

        public ReGeoCodeService(ExtensionService extension)
        {
            this.extension = extension ?? throw new ArgumentNullException(nameof(extension));
        }

        public IReadOnlyList<IReGeoCodeEngine> Engines => extension.ReGeoCodeEngines;

        public Task<LocationInfo> SearchAsync(IReGeoCodeEngine engine, MapPoint point, double radius)
        {
            return extension.SearchAsync(engine, point, radius);
        }
    }
}
