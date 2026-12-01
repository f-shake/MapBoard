using MapBoard.IO.Formats.Gps;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Util
{
    /// <summary>
    /// GPX 速度计算的边界与异常路径（D19）：
    /// 点数不足、缺少时间戳时不能抛异常，也不能算出错误的速度。
    /// </summary>
    public class GpxUtilityTests
    {
        private static GpxPoint CreatePoint(double longitude, DateTime? time)
        {
            return new GpxPoint(longitude, 39.9, null, time);
        }

        private static List<GpxPoint> CreateTrack(int count, bool withTime, double stepDegrees = 0.001, int stepSeconds = 10)
        {
            var points = new List<GpxPoint>();
            DateTime start = new DateTime(2026, 12, 1, 10, 0, 0);
            for (int i = 0; i < count; i++)
            {
                points.Add(CreatePoint(116.4 + i * stepDegrees, withTime ? start.AddSeconds(i * stepSeconds) : null));
            }
            return points;
        }

        [Theory]
        [InlineData(0)]
        [InlineData(1)]
        [InlineData(2)]
        public void GetMeanFilteredSpeeds_TooFewPoints_ReturnsEmptyWithoutThrowing(int count)
        {
            var points = CreateTrack(count, true);

            var speeds = GpxUtility.GetMeanFilteredSpeeds(points, 3, true);

            Assert.Empty(speeds);
        }

        [Fact]
        public void GetMeanFilteredSpeeds_TooFewPoints_WritesNaNWhenRequested()
        {
            var points = CreateTrack(2, true);

            GpxUtility.GetMeanFilteredSpeeds(points, 3, true);

            Assert.All(points, p => Assert.True(double.IsNaN(p.Speed)));
        }

        [Fact]
        public void GetMeanFilteredSpeeds_MissingTime_YieldsNaNSpeedsWithoutThrowing()
        {
            var points = CreateTrack(6, false);

            var speeds = GpxUtility.GetMeanFilteredSpeeds(points, 3, true);

            Assert.Equal(6, speeds.Count);
            Assert.All(speeds, s => Assert.True(double.IsNaN(s)));
            Assert.All(points, p => Assert.True(double.IsNaN(p.Speed)));
        }

        [Fact]
        public void GetMeanFilteredSpeeds_PartialMissingTime_OnlyAffectedPointsAreNaN()
        {
            var points = CreateTrack(9, true);
            points[4] = CreatePoint(116.404, null);

            var speeds = GpxUtility.GetMeanFilteredSpeeds(points, 3, true);

            Assert.Equal(9, speeds.Count);
            // 正常点仍能算出有限速度
            Assert.True(double.IsFinite(speeds[0]), $"正常点速度应为有限值，实际为 {speeds[0]}");
            Assert.True(speeds.Any(s => double.IsNaN(s)), "缺时间的点应当为 NaN");
        }

        [Fact]
        public void GetMeanFilteredSpeeds_NormalTrack_ProducesFiniteSpeeds()
        {
            var points = CreateTrack(9, true);

            var speeds = GpxUtility.GetMeanFilteredSpeeds(points, 3, true);

            Assert.Equal(9, speeds.Count);
            Assert.All(speeds, s => Assert.True(double.IsFinite(s), $"速度应为有限值，实际为 {s}"));
            Assert.All(points, p => Assert.True(double.IsFinite(p.Speed)));
        }

        [Fact]
        public void LoadColoredGpx_ShortTrackAndMissingTime_DoesNotThrow()
        {
            var overlay = new global::Esri.ArcGISRuntime.UI.GraphicsOverlay();

            // 2 个点构不成彩色线段，但也不能抛异常（此前会 throw ArgumentException）
            GpxUtility.LoadColoredGpx(CreateTrack(2, true), overlay.Graphics);
            Assert.Empty(overlay.Graphics);

            // 缺时间的轨迹仍应画出彩色线，只是速度色为默认
            GpxUtility.LoadColoredGpx(CreateTrack(6, false), overlay.Graphics);
            Assert.NotEmpty(overlay.Graphics);
        }

        [Fact]
        public void GetMaxSpeed_MissingTime_SkipsNaN()
        {
            // 缺时间时速度是 NaN，最大值必须按“没有有效速度”处理，不能把 NaN 传出去
            var points = CreateTrack(6, false);

            double maxSpeed = points.GetMaxSpeed();

            Assert.Equal(0, maxSpeed);

            var partial = CreateTrack(9, true);
            partial[4] = CreatePoint(116.404, null);
            double partialMax = partial.GetMaxSpeed();
            Assert.True(double.IsFinite(partialMax) && partialMax > 0, $"部分缺时间时最大速度应为有限正值，实际为 {partialMax}");
        }

        [Fact]
        public void GetMaxSpeed_TooFewPoints_ReturnsZero()
        {
            var points = CreateTrack(2, true);

            double maxSpeed = points.GetMaxSpeed();

            Assert.Equal(0, maxSpeed);
        }

        [Fact]
        public void GetMaxSpeed_NormalTrack_ReturnsPositiveValue()
        {
            var points = CreateTrack(9, true);

            double maxSpeed = points.GetMaxSpeed();

            Assert.True(maxSpeed > 0, $"最大速度应大于 0，实际为 {maxSpeed}");
        }

        [Fact]
        public void GetMeanFilteredSpeeds_InvalidWindow_Throws()
        {
            var points = CreateTrack(9, true);

            Assert.Throws<ArgumentException>(() => GpxUtility.GetMeanFilteredSpeeds(points, 2, false));
            Assert.Throws<ArgumentException>(() => GpxUtility.GetMeanFilteredSpeeds(points, 1, false));
        }
    }
}
