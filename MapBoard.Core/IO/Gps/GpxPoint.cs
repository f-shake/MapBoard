using CommunityToolkit.Mvvm.ComponentModel;
using Esri.ArcGISRuntime.Geometry;
using MapBoard;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Globalization;
using System.Linq;
using System.Xml;

namespace MapBoard.IO.Formats.Gps
{
    /// <summary>
    /// GPX trkpt对象
    /// </summary>
    public class GpxPoint : ObservableObject, IGpxElement
    {
        public HashSet<string> HiddenElements => hiddenElements;

        private Dictionary<string, string> extensions = new Dictionary<string, string>();
        private double speed;
        private DateTime? time;
        private double x;
        private double y;
        private double? z;

        private static readonly HashSet<string> hiddenElements = ["magvar", "geoidheight", "name", "cmt", "desc",
        "src","link","sym","type","fix","sat","hdop","vdop","pdop","ageofdgpsdata","dgpsid"];
        public GpxPoint(double x, double y, double? z, DateTime? time)
        {
            X = x;
            Y = y;
            Z = z;
            Time = time;
        }

        /// <summary>
        /// 其他属性
        /// </summary>
        public Dictionary<string, string> Extensions
        {
            get => extensions;
            set => SetProperty(ref extensions, value);
        }

        /// <summary>
        /// 速度，需要计算后得出
        /// </summary>
        public double Speed
        {
            get => speed;
            set => SetProperty(ref speed, value);
        }

        /// <summary>
        /// 时间
        /// </summary>
        public DateTime? Time
        {
            get => time;
            set => SetProperty(ref time, value);
        }

        /// <summary>
        /// 经度
        /// </summary>
        public double X
        {
            get => x;
            set => SetProperty(ref x, value);
        }

        /// <summary>
        /// 纬度
        /// </summary>
        public double Y
        {
            get => y;
            set => SetProperty(ref y, value);
        }

        /// <summary>
        /// 高程
        /// </summary>
        public double? Z
        {
            get => z;
            set => SetProperty(ref z, value);
        }

        public object Clone()
        {
            return new GpxPoint(X, Y, Z, Time)
            {
                Extensions = Extensions.ToDictionary(p => p.Key, p => p.Value)
            };
        }

        /// <summary>
        /// 转为ArcGIS的点
        /// </summary>
        /// <returns></returns>
        public MapPoint ToMapPoint()
        {
            if (!Z.HasValue)
            {
                throw new InvalidOperationException("指定的" + nameof(GpxPoint) + "没有高度信息");
            }
            return new MapPoint(X, Y, Z.Value, SpatialReferences.Wgs84);
        }

        /// <summary>
        /// 转为不含高程的ArcGIS的点
        /// </summary>
        /// <returns></returns>
        public MapPoint ToXYMapPoint()
        {
            return new MapPoint(X, Y, SpatialReferences.Wgs84);
        }
    }
}
