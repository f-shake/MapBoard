using System.Collections.Generic;
using System.Threading.Tasks;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// POI 搜索。ViewModel 只依赖这个接口，不碰 <c>ExtensionUtility</c> 的静态状态，
    /// 单测里可以直接替换成假实现。
    /// </summary>
    public interface IPoiSearchService
    {
        /// <summary>
        /// 已加载的 POI 引擎。
        /// </summary>
        IReadOnlyList<IPoiEngine> Engines { get; }

        /// <summary>
        /// 按中心点与半径做周边搜索。
        /// </summary>
        Task<PoiInfo[]> SearchAroundAsync(IPoiEngine engine, string keyword, MapPoint center, double radius);

        /// <summary>
        /// 在指定范围内搜索。
        /// </summary>
        Task<PoiInfo[]> SearchInExtentAsync(IPoiEngine engine, string keyword, Envelope extent);
    }
}
