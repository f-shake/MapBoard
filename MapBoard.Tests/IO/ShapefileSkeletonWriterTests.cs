using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO.Formats;
using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using Xunit;
using FieldInfo = MapBoard.Model.FieldInfo;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// 空骨架 writer 的纯托管测试（不需要 ArcGIS 加载，也不往仓库里写文件）。
    /// <para>
    /// golden 常量见 <see cref="ShapefileGoldenData"/>，来自 B3 之前旧实现（EGIS.ShapeFileLib 的
    /// ShapeFileWriter）的产物；采集方式与样本定义见 docs/refactor/2026-12-B3-plan.md §11.1。
    /// </para>
    /// <para>
    /// 唯一的例外是多点：旧实现建的 .shp 类型字节是 8（事后手工改的）、.shx 仍是 1；
    /// B3 裁决（Q1=B）两边都写 8，所以多点用例对 .shx 偏移 32 单独断言，其余字节仍逐字节比对。
    /// </para>
    /// </summary>
    public class ShapefileSkeletonWriterTests
    {
        private const string SampleName = "sample";

        private static readonly FieldInfo[] PointIntFields =
        [
            new FieldInfo("A", "A", FieldInfoType.Integer),
        ];

        private static readonly FieldInfo[] PolylineMixedFields =
        [
            new FieldInfo("Name", "名称", FieldInfoType.Text),
            new FieldInfo("Depth", "深度", FieldInfoType.Integer),
            new FieldInfo("Speed", "速度", FieldInfoType.Float),
            new FieldInfo("Day", "日期", FieldInfoType.Date),
            new FieldInfo("Stamp", "时间戳", FieldInfoType.DateTime),
        ];

        private static readonly FieldInfo[] PolygonLongNameFields =
        [
            new FieldInfo("ABCDEFGHIJ", "十字段名", FieldInfoType.Text),
        ];

        private static readonly FieldInfo[] MultipointTextFields =
        [
            new FieldInfo("Label", "标签", FieldInfoType.Text),
        ];

        private static readonly FieldInfo[] PointEightFields =
        [
            new FieldInfo("T1", "文本1", FieldInfoType.Text),
            new FieldInfo("T2", "文本2", FieldInfoType.Text),
            new FieldInfo("T3", "文本3", FieldInfoType.Text),
            new FieldInfo("T4", "文本4", FieldInfoType.Text),
            new FieldInfo("I1", "整数1", FieldInfoType.Integer),
            new FieldInfo("I2", "整数2", FieldInfoType.Integer),
            new FieldInfo("F1", "浮点1", FieldInfoType.Float),
            new FieldInfo("D1", "日期1", FieldInfoType.Date),
        ];

        // ---- golden 逐字节比对 ----

        [Fact]
        public void Write_PointWithoutFields_MatchesGolden()
        {
            AssertMatchesGolden(GeometryType.Point, [],
                ShapefileGoldenData.PointShp, ShapefileGoldenData.PointShx, ShapefileGoldenData.PointEmptyDbf);
        }

        [Fact]
        public void Write_PointWithIntegerField_MatchesGolden()
        {
            AssertMatchesGolden(GeometryType.Point, PointIntFields,
                ShapefileGoldenData.PointShp, ShapefileGoldenData.PointShx, ShapefileGoldenData.PointIntDbf);
        }

        [Fact]
        public void Write_PolylineWithMixedFields_MatchesGolden()
        {
            AssertMatchesGolden(GeometryType.Polyline, PolylineMixedFields,
                ShapefileGoldenData.PolylineShp, ShapefileGoldenData.PolylineShx, ShapefileGoldenData.PolylineMixedDbf);
        }

        [Fact]
        public void Write_PolygonWithTenCharFieldName_MatchesGolden()
        {
            AssertMatchesGolden(GeometryType.Polygon, PolygonLongNameFields,
                ShapefileGoldenData.PolygonShp, ShapefileGoldenData.PolygonShx, ShapefileGoldenData.PolygonLongNameDbf);
        }

        [Fact]
        public void Write_PointWithEightFields_MatchesGolden()
        {
            AssertMatchesGolden(GeometryType.Point, PointEightFields,
                ShapefileGoldenData.PointShp, ShapefileGoldenData.PointShx, ShapefileGoldenData.PointEightDbf);
        }

        [Fact]
        public void Write_Multipoint_MatchesGoldenExceptShxTypeByte()
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, GeometryType.Multipoint, MultipointTextFields);

            byte[] expectedShx = Convert.FromBase64String(ShapefileGoldenData.MultipointShx);
            byte[] actualShx = Read(directory, ".shx");

            Assert.Equal(Convert.FromBase64String(ShapefileGoldenData.MultipointShp), Read(directory, ".shp"));
            Assert.Equal(Convert.FromBase64String(ShapefileGoldenData.MultipointTextDbf), Read(directory, ".dbf"));

            // 旧实现的 .shx 类型字节是 1，新实现按裁决写 8；除这一个字节外必须完全一致
            Assert.Equal(1, expectedShx[32]);
            Assert.Equal(8, actualShx[32]);
            for (int i = 0; i < expectedShx.Length; i++)
            {
                if (i == 32)
                {
                    continue;
                }
                Assert.Equal(expectedShx[i], actualShx[i]);
            }
        }

        // ---- 头部与字段表结构 ----

        [Theory]
        [InlineData(GeometryType.Point, 1)]
        [InlineData(GeometryType.Polyline, 3)]
        [InlineData(GeometryType.Polygon, 5)]
        [InlineData(GeometryType.Multipoint, 8)]
        public void Write_ShapeHeader_HasSpecFields(GeometryType type, int expectedShapeType)
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, type, []);

            foreach (string extension in new[] { ".shp", ".shx" })
            {
                byte[] header = Read(directory, extension);
                Assert.Equal(100, header.Length);
                Assert.Equal(new byte[] { 0x00, 0x00, 0x27, 0x0A }, header[..4]);
                Assert.Equal(new byte[] { 0x00, 0x00, 0x00, 0x32 }, header[24..28]); // 文件长度 50 个 16 位字（大端）
                Assert.Equal(new byte[] { 0xE8, 0x03, 0x00, 0x00 }, header[28..32]); // 版本 1000（小端）
                Assert.Equal(expectedShapeType, BitConverter.ToInt32(header, 32));
                Assert.All(header[36..], b => Assert.Equal(0, b));
            }
        }

        [Fact]
        public void Write_DbfHeader_HasSpecFields()
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, GeometryType.Polyline, PolylineMixedFields);

            byte[] dbf = Read(directory, ".dbf");
            int fieldCount = PolylineMixedFields.Length;
            short expectedHeaderLength = (short)(33 + (32 * fieldCount));
            short expectedRecordLength = (short)(1 + (254 + 9 + 13 + 9 + 20));

            Assert.Equal((byte)0x03, dbf[0]);
            // 日期字节沿用旧实现的 DateTime.MinValue 编码，不写当天日期，产物才可复现
            Assert.Equal(new byte[] { 0x95, 0x01, 0x01 }, dbf[1..4]);
            Assert.Equal(0, BitConverter.ToInt32(dbf, 4));
            Assert.Equal(expectedHeaderLength, BitConverter.ToInt16(dbf, 8));
            Assert.Equal(expectedRecordLength, BitConverter.ToInt16(dbf, 10));
            Assert.All(dbf[12..32], b => Assert.Equal(0, b));
            Assert.Equal((byte)0x0D, dbf[expectedHeaderLength - 1]);
            Assert.Equal((byte)0x1A, dbf[^1]);
            Assert.Equal(expectedHeaderLength + 1, dbf.Length);
        }

        [Theory]
        [InlineData(FieldInfoType.Integer, 'N', 9, 0)]
        [InlineData(FieldInfoType.Float, 'N', 13, 6)]
        [InlineData(FieldInfoType.Date, 'D', 9, 0)]
        [InlineData(FieldInfoType.Text, 'C', 254, 0)]
        [InlineData(FieldInfoType.DateTime, 'C', 20, 0)]
        public void Write_DbfField_MapsTypeAndLength(FieldInfoType fieldType, char expectedType, int expectedLength, int expectedDecimalCount)
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, GeometryType.Point, [new FieldInfo("F", "F", fieldType)]);

            byte[] dbf = Read(directory, ".dbf");
            const int descriptorOffset = 32;
            Assert.Equal((byte)expectedType, dbf[descriptorOffset + 11]);
            Assert.Equal((byte)expectedLength, dbf[descriptorOffset + 16]);
            Assert.Equal((byte)expectedDecimalCount, dbf[descriptorOffset + 17]);
            Assert.Equal((byte)0x01, dbf[descriptorOffset + 20]); // work area id 沿用旧实现的 1
        }

        [Theory]
        [InlineData("A")]
        [InlineData("ABCDE")]
        [InlineData("ABCDEFGHIJ")]
        public void Write_DbfFieldName_IsPaddedTo11Bytes(string fieldName)
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, GeometryType.Point, [new FieldInfo(fieldName, fieldName, FieldInfoType.Text)]);

            byte[] dbf = Read(directory, ".dbf");
            byte[] nameArea = dbf[32..43];
            Assert.Equal(System.Text.Encoding.ASCII.GetBytes(fieldName), nameArea[..fieldName.Length]);
            Assert.All(nameArea[fieldName.Length..], b => Assert.Equal(0, b));
        }

        [Fact]
        public void Write_NonAsciiFieldName_ReplacesWithQuestionMark()
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, GeometryType.Point, [new FieldInfo("名称一二三四五六七八", "中文名", FieldInfoType.Text)]);

            byte[] nameArea = Read(directory, ".dbf")[32..43];
            Assert.Equal(Enumerable.Repeat((byte)'?', 10), nameArea[..10]);
            Assert.Equal(0, nameArea[10]);
        }

        [Fact]
        public void Write_PrjWgs84_MatchesEsriWgs84WkText()
        {
            // 生产链路（Shapefile.ExportFeatureTableAsync）传的是 SpatialReferences.Wgs84.WkText；
            // 它必须等于旧实现产物里的 .prj 内容，否则 golden 那层等价性就断了
            Assert.Equal(ShapefileGoldenData.PrjWgs84, SpatialReferences.Wgs84.WkText);
        }

        [Fact]
        public void Write_FieldTableOverflow_WritesNoFiles()
        {
            using var directory = new TestDirectory();
            FieldInfo[] fields = Enumerable.Range(0, 200)
                .Select(i => new FieldInfo($"F{i}", "文本", FieldInfoType.Text))
                .ToArray();

            Assert.Throws<InvalidOperationException>(() => WriteSkeleton(directory, GeometryType.Point, fields));
            // 校验在写任何文件之前完成：失败后目录里不能再有 .shp/.shx/.dbf，避免留下混合文件集
            Assert.Empty(Directory.GetFiles(directory.Path));
        }

        // ---- 边界与异常 ----

        [Fact]
        public void Write_FieldNameLongerThan10_Throws()
        {
            using var directory = new TestDirectory();
            var exception = Assert.Throws<ArgumentException>(() =>
                WriteSkeleton(directory, GeometryType.Point, [new FieldInfo("ABCDEFGHIJK", "超长", FieldInfoType.Text)]));
            Assert.Contains("ABCDEFGHIJK", exception.Message);
        }

        [Fact]
        public void Write_EmptyFieldName_Throws()
        {
            using var directory = new TestDirectory();
            Assert.Throws<ArgumentException>(() =>
                WriteSkeleton(directory, GeometryType.Point, [new FieldInfo("", "", FieldInfoType.Text)]));
        }

        [Fact]
        public void Write_UnknownFieldType_Throws()
        {
            using var directory = new TestDirectory();
            Assert.Throws<NotSupportedException>(() =>
                WriteSkeleton(directory, GeometryType.Point, [new FieldInfo("F", "F", (FieldInfoType)99)]));
        }

        [Fact]
        public void Write_RecordLengthOverflow_Throws()
        {
            using var directory = new TestDirectory();
            FieldInfo[] fields = Enumerable.Range(0, 200)
                .Select(i => new FieldInfo($"F{i}", "文本", FieldInfoType.Text))
                .ToArray();

            Assert.Throws<InvalidOperationException>(() => WriteSkeleton(directory, GeometryType.Point, fields));
        }

        [Fact]
        public void Write_HeaderLengthOverflow_Throws()
        {
            using var directory = new TestDirectory();
            FieldInfo[] fields = Enumerable.Range(0, 1100)
                .Select(i => new FieldInfo($"F{i}", "整数", FieldInfoType.Integer))
                .ToArray();

            Assert.Throws<InvalidOperationException>(() => WriteSkeleton(directory, GeometryType.Point, fields));
        }

        [Fact]
        public void Write_UnsupportedGeometryType_Throws()
        {
            using var directory = new TestDirectory();
            Assert.Throws<NotSupportedException>(() =>
                WriteSkeleton(directory, GeometryType.Envelope, []));
        }

        [Fact]
        public void Write_MissingDirectory_Throws()
        {
            using var directory = new TestDirectory();
            string missing = Path.Combine(directory.Path, "not-exists");
            Assert.Throws<DirectoryNotFoundException>(() =>
                ShapefileSkeletonWriter.Write(GeometryType.Point, missing, SampleName, [], SpatialReferences.Wgs84.WkText));
        }

        [Fact]
        public void Write_ExistingFiles_AreOverwrittenWithSameBytes()
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, GeometryType.Point, PointIntFields);
            byte[] first = Read(directory, ".dbf");
            WriteSkeleton(directory, GeometryType.Point, PointIntFields);
            Assert.Equal(first, Read(directory, ".dbf"));
        }

        [Fact]
        public void Write_WritesExactlyFiveFiles()
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, GeometryType.Point, PointIntFields);

            string[] files = Directory.GetFiles(directory.Path)
                .Select(Path.GetFileName)
                .OrderBy(p => p, StringComparer.Ordinal)
                .ToArray();
            Assert.Equal(new[] { "sample.cpg", "sample.dbf", "sample.prj", "sample.shp", "sample.shx" }, files);
        }

        // ---- 辅助 ----

        private static void AssertMatchesGolden(GeometryType type, FieldInfo[] fields,
            string shpBase64, string shxBase64, string dbfBase64)
        {
            using var directory = new TestDirectory();
            WriteSkeleton(directory, type, fields);

            Assert.Equal(Convert.FromBase64String(shpBase64), Read(directory, ".shp"));
            Assert.Equal(Convert.FromBase64String(shxBase64), Read(directory, ".shx"));
            Assert.Equal(Convert.FromBase64String(dbfBase64), Read(directory, ".dbf"));

            // .prj / .cpg：.prj 与旧实现采集的 golden 内容比对（不是和本次传进去的参数自证）
            byte[] prjBytes = File.ReadAllBytes(directory.GetPath(SampleName + ".prj"));
            Assert.Equal(System.Text.Encoding.UTF8.GetBytes(ShapefileGoldenData.PrjWgs84), prjBytes);
            Assert.Equal(System.Text.Encoding.ASCII.GetBytes("UTF-8"), Read(directory, ".cpg"));
            Assert.False(prjBytes.Length >= 3 && prjBytes[0] == 0xEF && prjBytes[1] == 0xBB && prjBytes[2] == 0xBF);
        }

        private static void WriteSkeleton(TestDirectory directory, GeometryType type, IEnumerable<FieldInfo> fields)
        {
            ShapefileSkeletonWriter.Write(type, directory.Path, SampleName, fields, SpatialReferences.Wgs84.WkText);
        }

        private static byte[] Read(TestDirectory directory, string extension)
        {
            return File.ReadAllBytes(directory.GetPath(SampleName + extension));
        }
    }
}
