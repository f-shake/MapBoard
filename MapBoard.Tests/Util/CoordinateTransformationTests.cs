using Esri.ArcGISRuntime.Geometry;
using MapBoard.Model;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Util
{
    /// <summary>
    /// 坐标转换（WGS84 / GCJ02 / BD09）的特征测试。
    /// 数据来源是 MapBoard.Core/Util/ChineseCoordinateTransformation.cs 的公开契约：
    /// 境外纠偏要判 OutOfChina 是行业惯例，但当前实现没有用这个判断，行为记录在
    /// “OutOfChinaPoint_StillOffset_D54” 一条里，缺陷编号见 docs/refactor/2026-12-baseline-inventory.md。
    /// </summary>
    public class CoordinateTransformationTests
    {
        /// <summary>天安门，WGS84。</summary>
        private const double TiananmenLon = 116.3913;
        private const double TiananmenLat = 39.9075;

        /// <summary>
        /// 往返误差上限（度）。GCJ02/BD09 的反算是“减掉偏移量”的近似算法，实测往返误差约 2.5e-6 度
        /// （≈0.27 米），所以取 1e-5 度（≈1.1 米）作为“能转回来”的判据，不追求米级以下精度。
        /// </summary>
        private const double RoundTripTolerance = 1e-5;

        /// <summary>
        /// BD09 往返要经过两次近似反算（BD09→GCJ02→WGS84 再回来），实测纬度误差约 2.3e-4 度（≈25 米），
        /// 这是标准近似算法的固有误差，所以单给一个 5e-4 度（≈55 米）的上限。
        /// </summary>
        private const double Bd09RoundTripTolerance = 5e-4;

        [Fact]
        public void SameSourceAndTarget_ReturnsSameInstance()
        {
            var point = new MapPoint(TiananmenLon, TiananmenLat);

            var result = CoordinateTransformation.Transformate(point, CoordinateSystem.WGS84, CoordinateSystem.WGS84);

            Assert.Same(point, result);
        }

        [Fact]
        public void Wgs84ToGcj02_InChina_AppliesOffset()
        {
            var wgs84 = new MapPoint(TiananmenLon, TiananmenLat);

            var gcj02 = CoordinateTransformation.Transformate(wgs84, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            double offset = Math.Sqrt(Math.Pow(gcj02.X - wgs84.X, 2) + Math.Pow(gcj02.Y - wgs84.Y, 2));
            // 中国境内火星坐标偏移量级是数百米，换算成度约 0.002~0.01
            Assert.InRange(offset, 0.002, 0.01);
        }

        [Fact]
        public void Wgs84ToGcj02AndBack_WithinTolerance()
        {
            var wgs84 = new MapPoint(TiananmenLon, TiananmenLat);

            var gcj02 = CoordinateTransformation.Transformate(wgs84, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);
            var roundTrip = CoordinateTransformation.Transformate(gcj02, CoordinateSystem.GCJ02, CoordinateSystem.WGS84);

            Assert.InRange(Math.Abs(roundTrip.X - wgs84.X), 0, RoundTripTolerance);
            Assert.InRange(Math.Abs(roundTrip.Y - wgs84.Y), 0, RoundTripTolerance);
        }

        [Fact]
        public void Gcj02ToWgs84AndBack_WithinTolerance()
        {
            var gcj02 = new MapPoint(116.3971, 39.9091);

            var wgs84 = CoordinateTransformation.Transformate(gcj02, CoordinateSystem.GCJ02, CoordinateSystem.WGS84);
            var roundTrip = CoordinateTransformation.Transformate(wgs84, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            Assert.InRange(Math.Abs(roundTrip.X - gcj02.X), 0, RoundTripTolerance);
            Assert.InRange(Math.Abs(roundTrip.Y - gcj02.Y), 0, RoundTripTolerance);
        }

        [Fact]
        public void Wgs84ToBd09AndBack_WithinTolerance()
        {
            var wgs84 = new MapPoint(TiananmenLon, TiananmenLat);

            var bd09 = CoordinateTransformation.Transformate(wgs84, CoordinateSystem.WGS84, CoordinateSystem.BD09);
            var roundTrip = CoordinateTransformation.Transformate(bd09, CoordinateSystem.BD09, CoordinateSystem.WGS84);

            double dx = Math.Abs(roundTrip.X - wgs84.X);
            double dy = Math.Abs(roundTrip.Y - wgs84.Y);
            Assert.True(dx < Bd09RoundTripTolerance, $"经度往返误差 {dx}");
            Assert.True(dy < Bd09RoundTripTolerance, $"纬度往返误差 {dy}");
        }

        [Fact]
        public void Gcj02ToBd09AndBack_WithinTolerance()
        {
            var gcj02 = new MapPoint(116.3971, 39.9091);

            var bd09 = CoordinateTransformation.Transformate(gcj02, CoordinateSystem.GCJ02, CoordinateSystem.BD09);
            var roundTrip = CoordinateTransformation.Transformate(bd09, CoordinateSystem.BD09, CoordinateSystem.GCJ02);

            double dx = Math.Abs(roundTrip.X - gcj02.X);
            double dy = Math.Abs(roundTrip.Y - gcj02.Y);
            Assert.True(dx < Bd09RoundTripTolerance, $"经度往返误差 {dx}");
            Assert.True(dy < Bd09RoundTripTolerance, $"纬度往返误差 {dy}");
        }

        [Fact]
        public void OutOfChinaPoint_StillOffset_D54()
        {
            // D54：WGS84ToGCJ02 没有使用 OutOfChina 判断，境外坐标也会被加偏移。
            // 本用例锁定“当前行为”，修掉 D54 时这条会失败，届时改为断言“境外不偏移”。
            var newYork = new MapPoint(-74.0059, 40.7128);

            var gcj02 = CoordinateTransformation.Transformate(newYork, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            double offset = Math.Sqrt(Math.Pow(gcj02.X - newYork.X, 2) + Math.Pow(gcj02.Y - newYork.Y, 2));
            Assert.True(offset > 1e-4, $"境外点当前仍会被偏移，实测偏移 {offset}");
        }

        [Theory]
        [InlineData(72.003, 30, true)]
        [InlineData(72.004, 30, false)]
        [InlineData(137.8347, 30, false)]
        [InlineData(137.8348, 30, true)]
        [InlineData(100, 0.8292, true)]
        [InlineData(100, 0.8293, false)]
        [InlineData(100, 55.8271, false)]
        [InlineData(100, 55.8272, true)]
        public void OutOfChina_ReturnsExpectedAtBoundaries(double lon, double lat, bool expected)
        {
            Assert.Equal(expected, ChineseCoordinateTransformation.OutOfChina(lat, lon));
        }

        [Fact]
        public void PointGeometry_KeepsTypeAndChangesCoordinate()
        {
            Geometry geometry = new MapPoint(TiananmenLon, TiananmenLat);

            var result = CoordinateTransformation.Transformate(geometry, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            Assert.IsType<MapPoint>(result);
            Assert.NotEqual(TiananmenLon, ((MapPoint)result).X);
        }

        [Fact]
        public void MultiPartPolyline_TransformsEveryVertex()
        {
            var expected = ChineseCoordinateTransformation.WGS84ToGCJ02(new MapPoint(116.40, 39.90));
            var polyline = new Polyline(new List<IEnumerable<MapPoint>>
            {
                new[] { new MapPoint(116.40, 39.90), new MapPoint(116.41, 39.91) },
                new[] { new MapPoint(116.42, 39.92) }
            });

            var result = (Polyline)CoordinateTransformation.Transformate(polyline, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            Assert.Equal(2, result.Parts.Count);
            Assert.Equal(expected.X, result.Parts[0].Points[0].X, 9);
            Assert.Equal(expected.Y, result.Parts[0].Points[0].Y, 9);
        }

        [Fact]
        public void Polygon_KeepsRingAndVertexCounts()
        {
            var polygon = new Polygon(new List<IEnumerable<MapPoint>>
            {
                new[]
                {
                    new MapPoint(116.40, 39.90),
                    new MapPoint(116.41, 39.90),
                    new MapPoint(116.41, 39.91),
                    new MapPoint(116.40, 39.90)
                }
            });

            var result = (Polygon)CoordinateTransformation.Transformate(polygon, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            Assert.Single(result.Parts);
            Assert.Equal(4, result.Parts[0].PointCount);
        }

        [Fact]
        public void Envelope_KeepsMinMaxOrder()
        {
            var envelope = new Envelope(116.40, 39.90, 116.41, 39.91);

            var result = (Envelope)CoordinateTransformation.Transformate(envelope, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            Assert.True(result.XMin < result.XMax);
            Assert.True(result.YMin < result.YMax);
        }

        [Fact]
        public void Multipoint_TransformsEveryPoint()
        {
            var inputs = new[]
            {
                new MapPoint(116.40, 39.90),
                new MapPoint(116.41, 39.91)
            };
            var multipoint = new Multipoint(inputs);

            var result = (Multipoint)CoordinateTransformation.Transformate(multipoint, CoordinateSystem.WGS84, CoordinateSystem.GCJ02);

            var outputs = result.Points.ToArray();
            Assert.Equal(inputs.Length, outputs.Length);
            for (int i = 0; i < inputs.Length; i++)
            {
                // 逐点与自己的输入比较：只有真的被转换过才算通过
                Assert.True(
                    Math.Abs(outputs[i].X - inputs[i].X) > 1e-9 && Math.Abs(outputs[i].Y - inputs[i].Y) > 1e-9,
                    $"第 {i} 个点没有被转换（输入 {inputs[i].X},{inputs[i].Y}；输出 {outputs[i].X},{outputs[i].Y}）");
            }
        }
    }
}
