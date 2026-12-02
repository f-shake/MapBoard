using System;
using System.Collections.Generic;
using System.IO;
using System.Threading.Tasks;
using CsvHelper;
using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO.Formats;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using Xunit;
using FieldInfo = MapBoard.Model.FieldInfo;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// D41：CSV 导出的表头必须是字段名（导入口径），时间必须带毫秒。
    /// </summary>
    public class CsvExportTests
    {
        private static readonly FieldInfo[] Fields =
        [
            new FieldInfo("Name", "名称", FieldInfoType.Text),
            new FieldInfo("When", "时间", FieldInfoType.DateTime),
        ];

        private static MapLayerInfo CreateLayerTemplate()
        {
            var layer = EmptyMapLayerInfo.CreateTemplate();
            layer.Fields = Fields;
            return layer;
        }

        [Fact]
        public async Task HeaderUsesFieldName_AndTimeKeepsMilliseconds_D41()
        {
            using var dir = new TestDirectory();
            ShapefileSkeletonWriter.Write(GeometryType.Point, dir.Path, "csv", Fields, SpatialReferences.Wgs84.WkText);
            ShapefileFeatureTable table = await ShapefileFeatureTable.OpenAsync(Path.Combine(dir.Path, "csv.shp"));
            try
            {
                var time = new DateTime(2026, 12, 2, 10, 11, 12, 345);
                Feature feature = table.CreateFeature(
                    new Dictionary<string, object> { ["Name"] = "甲", ["When"] = time },
                    new MapPoint(116.39, 39.90, SpatialReferences.Wgs84));

                string path = Path.Combine(dir.Path, "out.csv");
                await new Csv().ExportFeatureTableAsync(path, CreateLayerTemplate(), [feature]);

                string[] lines = File.ReadAllLines(path);
                // 表头是字段名（Name/When），不是显示名（名称/时间）
                Assert.Equal("ID,Name,When", lines[0]);
                Assert.DoesNotContain("名称", lines[0]);
                // 时间是固定格式、带毫秒，不随当前区域变化。具体钟点会因 shapefile 的 UTC 存储而偏移，这里只钉格式
                Assert.Matches(@"^1,甲,\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}$", lines[1]);
            }
            finally
            {
                table.Close();
            }
        }

        [Fact]
        public void ExportValueFormatter_WritesDateTimeWithMilliseconds()
        {
            using var directory = new TestDirectory();
            using var writer = new StringWriter();
            using var csv = new CsvWriter(writer, System.Globalization.CultureInfo.InvariantCulture);

            ExportValueFormatter.WriteField(csv, new DateTime(2026, 1, 2, 3, 4, 5, 6));
            csv.NextRecord();
            ExportValueFormatter.WriteField(csv, "文本");
            csv.NextRecord();
            // 移动地理数据库里的日期属性是 DateTimeOffset，必须走同一套格式
            ExportValueFormatter.WriteField(csv, new DateTimeOffset(2026, 1, 2, 3, 4, 5, 6, TimeSpan.FromHours(8)));
            csv.NextRecord();
            ExportValueFormatter.WriteField(csv, new DateOnly(2026, 1, 2));
            csv.NextRecord();
            ExportValueFormatter.WriteField(csv, null);
            csv.NextRecord();

            string[] lines = writer.ToString().Split(Environment.NewLine, StringSplitOptions.RemoveEmptyEntries);
            Assert.Equal("2026-01-02 03:04:05.006", lines[0]);
            Assert.Equal("文本", lines[1]);
            Assert.Matches(@"^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}$", lines[2]);
            Assert.Equal("2026-01-02", lines[3]);
        }
    }
}


