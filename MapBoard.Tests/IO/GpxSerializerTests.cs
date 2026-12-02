using MapBoard.IO.Formats.Gps;
using System;
using System.Linq;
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
            // 写出侧含轨迹名；解析侧在 B2 修复 D55 后也会读 trk 的 name/desc 子元素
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
        public void RoundTrip_UnderGermanCulture_KeepsDotDecimal_D18()
        {
            // D18：读写两侧原来都走 CurrentCulture，在小数点是逗号的区域会写出 116,3913 这种不合规范的坐标、
            // 读回时直接抛 FormatException。这里把当前区域切成 de-DE 来验证两侧都钉在不变文化上。
            var original = System.Globalization.CultureInfo.CurrentCulture;
            try
            {
                System.Globalization.CultureInfo.CurrentCulture = new System.Globalization.CultureInfo("de-DE");

                var document = new GpxDocument { Name = "德式区域" };
                var track = document.CreateTrack();
                var segment = track.CreateSegment();
                segment.Points.Add(new GpxPoint(116.3913, 39.9075, 45.5, new DateTime(2026, 12, 1, 10, 0, 0)));

                string xml = document.ToXmlString();
                Assert.Contains("lon=\"116.3913\"", xml);
                Assert.Contains("lat=\"39.9075\"", xml);
                Assert.Contains("<ele>45.5</ele>", xml);
                Assert.DoesNotContain("116,3913", xml);

                var loaded = GpxSerializer.LoadFromString(xml, "german.gpx");
                var point = loaded.Tracks[0].Segments[0].Points[0];
                Assert.Equal(116.3913, point.X, 6);
                Assert.Equal(39.9075, point.Y, 6);
                Assert.Equal(45.5, point.Z!.Value, 3);
            }
            finally
            {
                System.Globalization.CultureInfo.CurrentCulture = original;
            }
        }

        [Fact]
        public void LoadFromString_WithCommaDecimals_StillLoads_D18()
        {
            // 旧版本在逗号小数点区域写出的文件：不变文化解析失败后要能回退到当前区域，不能直接报错
            var original = System.Globalization.CultureInfo.CurrentCulture;
            try
            {
                System.Globalization.CultureInfo.CurrentCulture = new System.Globalization.CultureInfo("de-DE");
                const string xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?><gpx version=\"1.1\" creator=\"test\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk><trkseg><trkpt lat=\"39,9075\" lon=\"116,3913\"><ele>45,5</ele></trkpt></trkseg></trk></gpx>";

                var loaded = GpxSerializer.LoadFromString(xml, "legacy.gpx");
                var point = loaded.Tracks[0].Segments[0].Points[0];
                Assert.Equal(116.3913, point.X, 6);
                Assert.Equal(39.9075, point.Y, 6);
                Assert.Equal(45.5, point.Z!.Value, 3);
            }
            finally
            {
                System.Globalization.CultureInfo.CurrentCulture = original;
            }
        }

        [Fact]
        public void MultipleTracks_AllTracksAreLoaded_D55()
        {
            // D55：此前 LoadFromString 只取第一条 trk，多轨 GPX 会丢轨迹；现在应当全部读入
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
            int trkCount = System.Text.RegularExpressions.Regex.Matches(xml, "<trk[ >]").Count;
            Assert.Equal(2, trkCount);

            var loaded = GpxSerializer.LoadFromString(xml, "multi.gpx");

            Assert.Equal(2, loaded.Tracks.Count);
            Assert.All(loaded.Tracks, t => Assert.Equal(2, t.Segments.Count));
            Assert.Equal(["轨迹0", "轨迹1"], loaded.Tracks.Select(t => t.Name));
        }

        [Fact]
        public void TrackNameAndDescription_RoundTrip_D55()
        {
            // D55：name/desc 在 GPX 1.1 里是 trk 的子元素，此前只解析属性导致读不回来
            var document = new GpxDocument { Name = "文档", Description = "文档说明" };
            var track = document.CreateTrack();
            track.Name = "轨迹名";
            track.Description = "轨迹说明";
            track.CreateSegment().Points.Add(new GpxPoint(116.4, 39.9, null, null));

            var loaded = GpxSerializer.LoadFromString(document.ToXmlString(), "meta.gpx");

            Assert.Equal("文档说明", loaded.Description);
            var loadedTrack = Assert.Single(loaded.Tracks);
            Assert.Equal("轨迹名", loadedTrack.Name);
            Assert.Equal("轨迹说明", loadedTrack.Description);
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
