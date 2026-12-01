using MapBoard.IO.Formats.Gps;
using System;
using Xunit;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// GPX 解析与序列化的 round-trip 特征测试。
    /// 只用 LoadFromString / ToXmlString 这一对纯托管入口，不碰文件与网络。
    /// </summary>
    public class GpxSerializerTests
    {
        private const string EmptyGpx =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\"></gpx>";

        [Fact]
        public void RoundTrip_SingleTrackAndSegment()
        {
            var document = new GpxDocument { Name = "测试轨迹" };
            var track = document.CreateTrack();
            track.Name = "轨迹一";
            var segment = track.CreateSegment();
            segment.Points.Add(new GpxPoint(116.3913, 39.9075, 45.5, new DateTime(2026, 12, 1, 10, 0, 0)));
            segment.Points.Add(new GpxPoint(116.4013, 39.9175, 47.5, new DateTime(2026, 12, 1, 10, 1, 0)));

            string xml = document.ToXmlString();
            // 写出侧含轨迹名（解析侧不读 trk 的子元素，见 D55）
            Assert.Contains("轨迹一", xml);
            var loaded = GpxSerializer.LoadFromString(xml, "test.gpx");

            Assert.Equal("测试轨迹", loaded.Name);
            var loadedTrack = Assert.Single(loaded.Tracks);
            var loadedSegment = Assert.Single(loadedTrack.Segments);
            Assert.Equal(2, loadedSegment.Points.Count);
            Assert.Equal(116.3913, loadedSegment.Points[0].X, 6);
            Assert.Equal(39.9075, loadedSegment.Points[0].Y, 6);
            Assert.Equal(45.5, loadedSegment.Points[0].Z!.Value, 3);
            Assert.Equal(new DateTime(2026, 12, 1, 10, 0, 0), loadedSegment.Points[0].Time!.Value);
        }

        [Fact]
        public void MultipleTracks_OnlyFirstTrackIsLoaded_D55()
        {
            // D55：LoadFromString 用 gpxNode["trk"] 只取第一条 trk，多轨 GPX 会丢轨迹。
            // 本用例锁定当前行为；修 D55 时改成断言 2 条。
            var document = new GpxDocument { Name = "多条" };
            for (int i = 0; i < 2; i++)
            {
                var track = document.CreateTrack();
                track.Name = $"轨迹{i}";
                for (int j = 0; j < 2; j++)
                {
                    var segment = track.CreateSegment();
                    segment.Points.Add(new GpxPoint(116.4 + i, 39.9 + j, null, null));
                }
            }

            string xml = document.ToXmlString();
            // 写出是完整的：两条 trk 都在 XML 里
            int trkCount = System.Text.RegularExpressions.Regex.Matches(xml, "<trk[ >]").Count;
            Assert.Equal(2, trkCount);

            var loaded = GpxSerializer.LoadFromString(xml, "multi.gpx");
            var first = Assert.Single(loaded.Tracks);
            Assert.Equal(2, first.Segments.Count);
        }

        [Fact]
        public void RoundTrip_PointsWithoutTimeAndElevation()
        {
            var document = new GpxDocument();
            var segment = document.CreateTrack().CreateSegment();
            segment.Points.Add(new GpxPoint(116.4, 39.9, null, null));

            var loaded = GpxSerializer.LoadFromString(document.ToXmlString(), "noext.gpx");

            var point = loaded.Tracks[0].Segments[0].Points[0];
            Assert.Null(point.Z);
            Assert.Null(point.Time);
            Assert.Equal(116.4, point.X, 6);
            Assert.Equal(39.9, point.Y, 6);
        }

        [Fact]
        public void ToXmlString_ProducesGpxRootElement()
        {
            var document = new GpxDocument { Name = "空文档" };

            string xml = document.ToXmlString();

            Assert.False(string.IsNullOrWhiteSpace(xml));
            Assert.Contains("<gpx", xml);
        }

        [Fact]
        public void EmptyDocument_SerializesAndLoadsAsEmpty()
        {
            var loaded = GpxSerializer.LoadFromString(EmptyGpx, "empty.gpx");

            Assert.Empty(loaded.Tracks);
        }

        [Fact]
        public void LoadFromString_InvalidXml_Throws()
        {
            Assert.ThrowsAny<Exception>(() => GpxSerializer.LoadFromString("这不是 XML", "bad.gpx"));
        }

        [Fact]
        public void LoadFromString_EmptyString_Throws()
        {
            Assert.ThrowsAny<Exception>(() => GpxSerializer.LoadFromString(string.Empty, "bad.gpx"));
        }
    }
}
