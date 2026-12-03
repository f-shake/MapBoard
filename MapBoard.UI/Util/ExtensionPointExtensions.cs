using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Model;

namespace MapBoard.Util
{
    /// <summary>
    /// 扩展搜索结果与 ArcGIS 几何类型之间的转换扩展方法。
    /// </summary>
    /// <remarks>
    /// 从原 <c>ExtensionUtility</c> 拆出来：扩展方法必须放在静态类里，而 <see cref="ExtensionService"/>
    /// 已改成实例服务（B11.1），两者只能分开放。
    /// </remarks>
    public static class ExtensionPointExtensions
    {
        /// <summary>
        /// <see cref="Location"/>转<see cref="MapPoint"/>
        /// </summary>
        public static MapPoint ToMapPoint(this Location location)
        {
            return new MapPoint(location.Longitude, location.Latitude, SpatialReferences.Wgs84);
        }

        /// <summary>
        /// <see cref="MapPoint"/>转<see cref="Location"/>
        /// </summary>
        public static Location ToLocation(this MapPoint point)
        {
            return new Location(point.X, point.Y);
        }
    }
}
