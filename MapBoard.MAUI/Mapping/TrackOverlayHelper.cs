using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Symbology;
using Esri.ArcGISRuntime.UI;
using MapBoard.IO.Formats.Gps;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using Color = System.Drawing.Color;

namespace MapBoard.Mapping
{
    public class TrackOverlayHelper
    {
        MapPoint firstPoint = null;

        /// <summary>
        /// 已累计的轨迹里程（米）。
        /// 由本类自己维护：AddPoint 累加、Clear 归零、加载已有 GPX 后从最后一条带 Distance 的图形续接。
        /// 以前是从上一条图形的 Attributes["Distance"] 反推的，遇到没有属性的断连虚线会抛 KeyNotFoundException。
        /// </summary>
        private double accumulatedDistance;

        /// <summary>
        /// 上一条图形不可用、需要重新开段时置位：此时 firstPoint 已表示新段的起点，下一个点直接画两点连线。
        /// </summary>
        private bool isSegmentRestarted;

        public TrackOverlayHelper(GraphicsOverlay overlay)
        {
            Overlay = overlay;
        }

        public GraphicsOverlay Overlay { get; }

        public void AddPoint(double x, double y, DateTime time, double speed, double? altitude)
        {
            MapPoint thisPoint = new MapPoint(x, y, SpatialReferences.Wgs84);
            double distance = 0;
            Polyline line;
            if (firstPoint == null) //第一个点
            {
                firstPoint = thisPoint;
                return;
            }
            if (isSegmentRestarted || Overlay.Graphics.Count == 0) //当前段的第一条线
            {
                line = new Polyline(new MapPoint[] { firstPoint, thisPoint }, SpatialReferences.Wgs84);
                distance = accumulatedDistance + GeometryUtility.GetDistance(firstPoint, thisPoint);
                isSegmentRestarted = false;
            }
            else if (TryGetLastPoints(out MapPoint lastLastPoint, out MapPoint lastPoint))
            {
                //通过连接最新点、之前的点、之前之前的点共三个点，
                //避免仅连接两个点时会出现的小角度转弯时端点存在“缝隙”的小问题
                line = new Polyline(new MapPoint[] { lastLastPoint, lastPoint, thisPoint }, SpatialReferences.Wgs84);
                distance = accumulatedDistance + GeometryUtility.GetDistance(lastPoint, thisPoint);
            }
            else
            {
                //上一条图形不是可用的折线（例如别的来源的图形，取不到最近两个点），
                //从当前点重新开段：本点先作为新段的起点，等下一个点再连线，不能抛异常
                firstPoint = thisPoint;
                isSegmentRestarted = true;
                return;
            }
            Graphic graphic = new Graphic(line);
            graphic.Attributes.Add("Speed", speed);
            graphic.Attributes.Add("Time", time);
            if (altitude.HasValue)
            {
                graphic.Attributes.Add("Altitude", altitude.Value);
            }
            graphic.Attributes.Add("Distance", distance);
            Overlay.Graphics.Add(graphic);
            accumulatedDistance = distance;
        }

        /// <summary>
        /// 取上一条图形最近的两个点，用于三点连线。
        /// 上一条不是至少有两个点的折线时返回 false，由调用方重新开段。
        /// </summary>
        private bool TryGetLastPoints(out MapPoint lastLastPoint, out MapPoint lastPoint)
        {
            lastLastPoint = null;
            lastPoint = null;
            if (Overlay.Graphics.Count == 0 || !(Overlay.Graphics[^1].Geometry is Polyline lastLine))
            {
                return false;
            }
            if (lastLine.Parts.Count == 0 || lastLine.Parts[0].PointCount < 2)
            {
                return false;
            }
            lastLastPoint = lastLine.Parts[0].Points[^2];
            lastPoint = lastLine.Parts[0].Points[^1];
            return true;
        }

        public void Clear()
        {
            Overlay.Graphics.Clear();
            firstPoint = null;
            accumulatedDistance = 0;
            isSegmentRestarted = false;
        }

        public async Task<Envelope> LoadColoredGpxAsync(GpxDocument gpx)
        {
            Clear();
            await Task.Run(() =>
            {
                GpxUtility.LoadColoredGpx(gpx.Tracks[0].GetPoints(), Overlay.Graphics);
            });
            //续接已有轨迹的里程：累计值取 GPX 全部相邻点的距离之和，
            //与 GpxUtility 写进图形 Distance 的口径一致（断连段同样计入里程，只是不画线）。
            accumulatedDistance = gpx.Tracks[0].GetPoints().GetDistance();
            return Overlay.Extent;
        }
    }
}
