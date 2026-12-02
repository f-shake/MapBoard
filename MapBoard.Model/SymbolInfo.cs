using CommunityToolkit.Mvvm.ComponentModel;
using System;
using System.Drawing;

namespace MapBoard.Model
{
    /// <summary>
    /// 符号信息
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ObservableObject.SetProperty{T}"/> 显式通知。
    /// </remarks>
    public class SymbolInfo : ObservableObject, ICloneable
    {
        private int arrow = 0;
        private Color fillColor = Color.Green;
        private int fillStyle = 6;
        private Color lineColor = Color.Red;
        private int lineStyle = 5;
        private double outlineWidth = 2;
        private int pointStyle = 0;
        private double size = 6;

        /// <summary>
        /// 默认折线符号
        /// </summary>
        public static SymbolInfo DefaultLineSymbol =>
            new SymbolInfo()
            {
                OutlineWidth = 2,
                LineColor = ColorTranslator.FromHtml("#BB12EDED"),
            };

        /// <summary>
        /// 默认点符号
        /// </summary>
        public static SymbolInfo DefaultPointSymbol =>
            new SymbolInfo()
            {
                Size = 6,
                OutlineWidth = 1,
                FillColor = ColorTranslator.FromHtml("#FFE36C09"),
                LineColor = ColorTranslator.FromHtml("#FFF2F2F2"),
            };

        /// <summary>
        /// 默认多边形符号
        /// </summary>
        public static SymbolInfo DefaultPolygonSymbol =>
            new SymbolInfo()
            {
                OutlineWidth = 2,
                FillColor = ColorTranslator.FromHtml("#66008000"),
                LineColor = ColorTranslator.FromHtml("#FF92CDDC"),
            };

        /// <summary>
        /// 箭头位置（SimpleLineSymbolMarkerPlacement）
        /// </summary>
        public int Arrow
        {
            get => arrow;
            set => SetProperty(ref arrow, value);
        }

        /// <summary>
        /// 填充（点、多边形）颜色
        /// </summary>
        public Color FillColor
        {
            get => fillColor;
            set => SetProperty(ref fillColor, value);
        }

        /// <summary>
        /// 填充风格（SimpleFillSymbolStyle）
        /// </summary>
        public int FillStyle
        {
            get => fillStyle;
            set => SetProperty(ref fillStyle, value);
        }

        /// <summary>
        /// 外描边（点、多边形）、线（折线）粗细
        /// </summary>
        public Color LineColor
        {
            get => lineColor;
            set => SetProperty(ref lineColor, value);
        }

        /// <summary>
        /// 线风格（SimpleLineSymbolStyle）
        /// </summary>
        public int LineStyle
        {
            get => lineStyle;
            set => SetProperty(ref lineStyle, value);
        }

        /// <summary>
        /// 外描边（点、多边形）、线（折线）颜色
        /// </summary>
        public double OutlineWidth
        {
            get => outlineWidth;
            set => SetProperty(ref outlineWidth, value);
        }

        /// <summary>
        /// 点风格（SimpleMarketSymbolStyle）
        /// </summary>
        public int PointStyle
        {
            get => pointStyle;
            set => SetProperty(ref pointStyle, value);
        }

        /// <summary>
        /// 直径（点）
        /// </summary>
        public double Size
        {
            get => size;
            set => SetProperty(ref size, value);
        }

        public object Clone()
        {
            return MemberwiseClone();
        }
    }
}
