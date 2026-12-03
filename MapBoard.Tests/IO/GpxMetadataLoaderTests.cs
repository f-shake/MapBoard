using MapBoard.IO.Formats.Gps;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.IO;
using System.Xml;
using Xunit;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// <see cref="GpxSerializer.LoadMetadatasFromFileAsync"/> 的特征测试（D86：紧凑 GPX 漏读 metadata）。
    /// 只读元数据、不解析轨迹点，所以这些用例同时锁住“返回的 Tracks 为空”的设计。
    /// </summary>
    public class GpxMetadataLoaderTests
    {
        /// <summary>紧凑写法：gpx 与 metadata 之间没有空白（D86 的触发条件）。</summary>
        private const string CompactGpx =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>" +
            "<gpx version=\"1.1\" creator=\"紧凑工具\" xmlns=\"http://www.topografix.com/GPX/1/1\">" +
            "<metadata><name>紧凑轨迹</name><time>2026-12-03T02:30:00.000Z</time></metadata>" +
            "<trk><trkseg><trkpt lat=\"39.9\" lon=\"116.4\"/></trkseg></trk></gpx>";

        /// <summary>带缩进的老写法：修复前唯一能读到的形态。</summary>
        private const string IndentedGpx =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
            "<gpx version=\"1.1\" creator=\"缩进工具\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n" +
            "  <metadata>\n" +
            "    <name>缩进轨迹</name>\n" +
            "    <time>2026-12-03T03:30:00.000Z</time>\n" +
            "  </metadata>\n" +
            "</gpx>";

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_CompactGpx_ReadsMetadata_D86()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("compact.gpx", CompactGpx);

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            Assert.Equal("紧凑轨迹", gpx.Name);
            Assert.Equal(new DateTime(2026, 12, 3, 2, 30, 0, DateTimeKind.Utc).ToUniversalTime(), gpx.Time.ToUniversalTime());
            // 同一状态机顺带修的：creator 属性原来也读不到
            Assert.Equal("紧凑工具", gpx.Creator);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_IndentedGpx_ReadsMetadata()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("indented.gpx", IndentedGpx);

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            Assert.Equal("缩进轨迹", gpx.Name);
            Assert.Equal("缩进工具", gpx.Creator);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_CompactMetadataChildren_ReadsAllFields()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("compact-children.gpx",
                "<gpx version=\"1.1\" creator=\"a\"><metadata><name>名</name><desc>述</desc><author><name>作者</name></author></metadata></gpx>");

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            Assert.Equal("名", gpx.Name);
            Assert.Equal("述", gpx.Description);
            // GPX 1.1 的 author 是复合元素，原来这种写法会抛 XmlException
            Assert.Equal("作者", gpx.Author);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_ReadsDistanceAndDurationExtensions()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("extensions.gpx",
                "<gpx version=\"1.1\"><metadata><extensions><distance>1234.5</distance><duration>01:02:03</duration></extensions></metadata></gpx>");

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            Assert.Equal(1234.5, gpx.Distance, 3);
            Assert.Equal(new TimeSpan(1, 2, 3), gpx.Duration);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_NoMetadata_ReturnsEmptyDocumentWithoutThrowing()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("no-metadata.gpx",
                "<gpx version=\"1.1\" creator=\"c\"><trk><trkseg><trkpt lat=\"1\" lon=\"2\"/></trkseg></trk></gpx>");

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            Assert.Null(gpx.Name);
            Assert.Equal("c", gpx.Creator);
            Assert.Equal(default, gpx.Time);
            Assert.Empty(gpx.Tracks);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_SelfClosingMetadata_DoesNotSwallowTrackContent()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("self-closing.gpx",
                "<gpx version=\"1.1\"><metadata/><trk><name>轨迹名</name></trk></gpx>");

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            // 修复前：自闭合 metadata 会让读取一路跑到文件尾，把 trk 的 name 当成文档级元数据
            Assert.Null(gpx.Name);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_DoesNotParseTracks()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("track-points.gpx", CompactGpx);

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            // 只读元数据是设计约定：安卓轨迹列表一次最多加载 50 个文件，不能把每条轨迹的点都读进来
            Assert.Empty(gpx.Tracks);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_PrefixedNamespace_ReadsMetadata()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("prefixed.gpx",
                "<gpx:gpx xmlns:gpx=\"http://www.topografix.com/GPX/1/1\" version=\"1.1\" creator=\"前缀工具\">" +
                "<gpx:metadata><gpx:name>前缀轨迹</gpx:name><gpx:time>2026-12-03T04:30:00.000Z</gpx:time></gpx:metadata>" +
                "<gpx:trk><gpx:trkseg><gpx:trkpt lat=\"1\" lon=\"2\"/></gpx:trkseg></gpx:trk></gpx:gpx>");

            GpxDocument gpx = await GpxSerializer.LoadMetadatasFromFileAsync(file);

            // 加载器按 LocalName 判断根与 metadata，带前缀的元素也能读（D87 只覆盖 LoadFromString 那条路径）
            Assert.Equal("前缀轨迹", gpx.Name);
            Assert.Equal("前缀工具", gpx.Creator);
            Assert.Equal(new DateTime(2026, 12, 3, 4, 30, 0, DateTimeKind.Utc).ToUniversalTime(), gpx.Time.ToUniversalTime());
            Assert.Empty(gpx.Tracks);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_DirectDistanceAndDuration_UsesLenientMapping()
        {
            using var directory = new TestDirectory();
            string valid = directory.CreateFile("direct-values.gpx",
                "<gpx version=\"1.1\"><metadata><distance>1234.5</distance><duration>01:02:03</duration></metadata></gpx>");
            string invalid = directory.CreateFile("direct-invalid.gpx",
                "<gpx version=\"1.1\"><metadata><distance>不是数字</distance><duration>坏时长</duration></metadata></gpx>");

            GpxDocument parsed = await GpxSerializer.LoadMetadatasFromFileAsync(valid);
            Assert.Equal(1234.5, parsed.Distance, 3);
            Assert.Equal(new TimeSpan(1, 2, 3), parsed.Duration);

            // 非标准的直属 distance/duration 与 LoadFromString 一样容错：解析不了就忽略，不抛异常
            GpxDocument ignored = await GpxSerializer.LoadMetadatasFromFileAsync(invalid);
            Assert.Equal(0, ignored.Distance);
            Assert.Equal(TimeSpan.Zero, ignored.Duration);
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_InvalidMetadataTime_ThrowsFormatException()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("bad-time.gpx",
                "<gpx version=\"1.1\"><metadata><time>不是时间</time></metadata></gpx>");

            // 保持原来的契约：元数据里的时间格式不对就抛，交给上层把文件计入“无法读取”
            await Assert.ThrowsAsync<FormatException>(() => GpxSerializer.LoadMetadatasFromFileAsync(file));
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_MalformedXml_ThrowsXmlException()
        {
            using var directory = new TestDirectory();
            string file = directory.CreateFile("malformed.gpx", "<gpx><metadata>");

            await Assert.ThrowsAsync<XmlException>(() => GpxSerializer.LoadMetadatasFromFileAsync(file));
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_MissingFile_ThrowsArgumentException()
        {
            using var directory = new TestDirectory();
            string file = directory.GetPath("not-exists.gpx");

            await Assert.ThrowsAsync<ArgumentException>(() => GpxSerializer.LoadMetadatasFromFileAsync(file));
        }

        [Fact]
        public async System.Threading.Tasks.Task LoadMetadatasFromFileAsync_EmptyFilePath_ThrowsArgumentException()
        {
            await Assert.ThrowsAsync<ArgumentException>(() => GpxSerializer.LoadMetadatasFromFileAsync(""));
        }
    }
}
