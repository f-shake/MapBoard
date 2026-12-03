using Esri.ArcGISRuntime.Geometry;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Threading.Tasks;

namespace MapBoard.Util
{
    /// <summary>
    /// 菜单中光标位置信息工具
    /// </summary>
    public static class LocationMenuUtility
    {
        /// <summary>
        /// 获取显示在菜单中的位置信息的字符串
        /// </summary>
        /// <param name="location"></param>
        /// <returns></returns>
        public static string GetLocationMenuString(MapPoint location)
        {
            if ((location.SpatialReference?.Wkid ?? 4326) != 4326)
            {
                location = location.ToWgs84();
            }
            return $"经度：{$"{location.X,10:0.000000}"}{Environment.NewLine}纬度：{location.Y,11:0.000000}";
        }

        /// <summary>
        /// 获取复制到剪贴板中的位置信息字符串
        /// </summary>
        /// <param name="location"></param>
        /// <param name="settings">设置（剪贴板坐标格式）</param>
        /// <returns></returns>
        public static string GetLocationClipboardString(MapPoint location, ISettingsService settings)
        {
            if ((location.SpatialReference?.Wkid ?? 4326) != 4326)
            {
                location = location.ToWgs84();
            }
            return settings.LocationClipboardFormat
                .Replace("{经度}", location.X.ToString("0.000000"))
                .Replace("{Longitude}", location.X.ToString("0.000000"))
                .Replace("{Lon}", location.X.ToString("0.000000"))
                .Replace("{Lng}", location.X.ToString("0.000000"))
                .Replace("{纬度}", location.Y.ToString("0.000000"))
                .Replace("{Latitude}", location.Y.ToString("0.000000"))
                .Replace("{Lat}", location.Y.ToString("0.000000"))
                .Replace("\\n", Environment.NewLine)
                .Replace("\\t", "\t");
        }
    }
}
