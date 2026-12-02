using System.Collections.Generic;
using System.Threading.Tasks;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 逆地理编码（坐标转地址）。
    /// </summary>
    public interface IReGeoCodeService
    {
        /// <summary>
        /// 已加载的逆地理编码引擎。
        /// </summary>
        IReadOnlyList<IReGeoCodeEngine> Engines { get; }

        /// <summary>
        /// 查询指定坐标附近的地址信息。
        /// </summary>
        Task<LocationInfo> SearchAsync(IReGeoCodeEngine engine, MapPoint point, double radius);
    }
}
