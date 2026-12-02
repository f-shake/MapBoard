using MapBoard.Presentation.Models;
using System;

namespace MapBoard.Presentation.Util
{
    /// <summary>
    /// 侧栏比例尺区域的纯计算：层级百分比、比例尺文本、比例尺条长度、层级反算。
    /// </summary>
    /// <remarks>
    /// 这里只做数学，不碰 WPF 控件也不碰 ArcGIS 类型，所以可以在单测里直接跑（D25 的计算部分下沉）。
    /// 所有对外方法都保证“不抛”：比例尺为 0 / 负数 / <see cref="double.NaN"/> / 无穷大时返回安全值。
    /// </remarks>
    public static class MapScaleCalculator
    {
        /// <summary>
        /// 缩放层级百分比的下限。
        /// </summary>
        public const double MinLevel = 0;

        /// <summary>
        /// 缩放层级百分比的上限。
        /// </summary>
        public const double MaxLevel = 100;

        /// <summary>
        /// 由当前比例尺算缩放层级百分比，结果钳制在 0~100。
        /// </summary>
        /// <param name="mapScale">地图当前比例尺（1:?）。</param>
        /// <param name="maxScale">地图允许的最大比例尺。</param>
        /// <returns>0~100；无法计算时返回 0。</returns>
        public static double ComputeLevel(double mapScale, double maxScale)
        {
            // 0、负数、NaN、无穷大都没有对应的层级：Math.Log 会得到 NaN/Inf，
            // 而 Math.Clamp(NaN) 仍然返回 NaN，所以必须先挡掉非法输入
            if (!IsPositiveFinite(mapScale) || !IsPositiveFinite(maxScale))
            {
                return MinLevel;
            }

            double level = 5 * (20 + Math.Log(maxScale / mapScale, 2));
            if (double.IsNaN(level))
            {
                return MinLevel;
            }

            // 上限钳制就是 D47 的另一半：以前只有下限，比例尺小于最大比例尺时滑块会拿到 >100 的值
            return Math.Clamp(level, MinLevel, MaxLevel);
        }

        /// <summary>
        /// 把当前比例尺格式化成界面上的数字部分：超过一万时按“万”显示，否则取整。
        /// </summary>
        /// <param name="mapScale">地图当前比例尺（1:?）。</param>
        public static string FormatScale(double mapScale)
        {
            if (!double.IsFinite(mapScale))
            {
                return 0d.ToString("0");
            }

            return mapScale > 10000
                ? (mapScale / 10000).ToString("0.00") + "万"
                : mapScale.ToString("0");
        }

        /// <summary>
        /// 算比例尺条代表的真实长度并格式化，例如 <c>12.34m</c>。
        /// </summary>
        /// <param name="unitsPerPixel">地图上每像素代表的地面长度（米）。</param>
        /// <param name="panelWidth">比例尺条所在的像素宽度。</param>
        /// <param name="latitude">当前纬度（度），用于扣除经线收敛。</param>
        public static string FormatScaleBarLength(double unitsPerPixel, double panelWidth, double latitude)
        {
            if (!double.IsFinite(unitsPerPixel) || !double.IsFinite(panelWidth) || !double.IsFinite(latitude))
            {
                return 0d.ToString("0.00") + "m";
            }

            double length = unitsPerPixel * panelWidth * Math.Cos(Math.PI / 180 * latitude);
            if (!double.IsFinite(length))
            {
                return 0d.ToString("0.00") + "m";
            }

            return length.ToString("0.00") + "m";
        }

        /// <summary>
        /// 由缩放层级百分比反算目标比例尺：<c>maxScale / 2^(level/5-20)</c>。
        /// </summary>
        /// <param name="level">缩放层级百分比（0~100）。</param>
        /// <param name="maxScale">地图允许的最大比例尺。</param>
        /// <returns>目标比例尺；参数非法时返回 0。</returns>
        public static double ComputeTargetScale(double level, double maxScale)
        {
            if (!double.IsFinite(level) || !IsPositiveFinite(maxScale))
            {
                return 0;
            }

            return maxScale / Math.Pow(2, level / 5 - 20);
        }

        /// <summary>
        /// 一次性算出侧栏需要的全部文本。没有可用纬度（例如视角变化、鼠标还没进过地图）时不产出比例尺条长度。
        /// </summary>
        /// <param name="mapScale">地图当前比例尺（1:?）。</param>
        /// <param name="maxScale">地图允许的最大比例尺。</param>
        /// <param name="unitsPerPixel">地图上每像素代表的地面长度（米）。</param>
        /// <param name="panelWidth">比例尺条所在的像素宽度。</param>
        /// <param name="latitude">鼠标位置的纬度（度），没有新位置时为 null。</param>
        public static MapScaleTextInfo Compute(
            double mapScale,
            double maxScale,
            double unitsPerPixel,
            double panelWidth,
            double? latitude)
        {
            double level = ComputeLevel(mapScale, maxScale);
            string scaleBarLength = latitude.HasValue
                ? FormatScaleBarLength(unitsPerPixel, panelWidth, latitude.Value)
                : string.Empty;

            return new MapScaleTextInfo(
                FormatScale(mapScale),
                scaleBarLength,
                level,
                level.ToString("0") + "%");
        }

        private static bool IsPositiveFinite(double value) => double.IsFinite(value) && value > 0;
    }
}
