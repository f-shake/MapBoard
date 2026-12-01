using System;

namespace MapBoard.IO.Formats
{
    /// <summary>
    /// OpenLayers 导出时的视口换算。抽成纯函数是为了能脱离 ArcGIS 与文件系统直接单元测试（D37）：
    /// 单点图层/空图层的范围宽度为 0，原先会让 log 算出 Infinity 再转 int 抛异常。
    /// </summary>
    internal static class OpenLayersViewport
    {
        /// <summary>默认视口经度</summary>
        public const double DefaultLon = 0;

        /// <summary>默认视口纬度</summary>
        public const double DefaultLat = 0;

        /// <summary>默认缩放级别</summary>
        public const int DefaultZoom = 2;

        /// <summary>最小缩放级别</summary>
        public const int MinZoom = 1;

        /// <summary>最大缩放级别</summary>
        public const int MaxZoom = 19;

        /// <summary>
        /// 由 Web 墨卡托范围宽度换算 OpenLayers 的 zoom 级别。
        /// 宽度非法（≤0/NaN/∞）时返回默认级别，合法时夹到 [<see cref="MinZoom"/>, <see cref="MaxZoom"/>]。
        /// </summary>
        public static int ZoomFromWidth(double webMercatorWidth)
        {
            if (double.IsNaN(webMercatorWidth) || double.IsInfinity(webMercatorWidth) || webMercatorWidth <= 0)
            {
                return DefaultZoom;
            }

            double zoom = Math.Round(Math.Log(1e8 / webMercatorWidth, 2));
            if (double.IsNaN(zoom) || double.IsInfinity(zoom))
            {
                return DefaultZoom;
            }
            return (int)Math.Clamp(zoom, MinZoom, MaxZoom);
        }
    }
}
