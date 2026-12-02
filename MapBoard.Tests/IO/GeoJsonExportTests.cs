using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO.Formats;
using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using Xunit;
using FieldInfo = MapBoard.Model.FieldInfo;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// D20：没有几何的要素导不出去，必须统计出来并回报，而不是静默丢弃。
    /// </summary>
    public class GeoJsonExportTests
    {
        private static readonly FieldInfo[] Fields =
        [
            new FieldInfo("Name", "名称", FieldInfoType.Text),
        ];

        private static async Task<(ShapefileFeatureTable table, string directory)> CreateTableAsync(TestDirectory dir)
        {
            string shpPath = Path.Combine(dir.Path, "export.shp");
            ShapefileSkeletonWriter.Write(GeometryType.Point, dir.Path, "export", Fields,
                SpatialReferences.Wgs84.WkText);
            return (await ShapefileFeatureTable.OpenAsync(shpPath), dir.Path);
        }

        [Fact]
        public async Task FeatureWithoutGeometry_IsCountedAndSkipped_D20()
        {
            using var dir = new TestDirectory();
            var (table, _) = await CreateTableAsync(dir);
            try
            {
                // 有几何的要素：正常导出
                Feature withGeometry = table.CreateFeature(
                    new Dictionary<string, object> { ["Name"] = "有几何" },
                    new MapPoint(116.39, 39.90, SpatialReferences.Wgs84));
                // 空记录（属性表里新增但没画图的行）：几何为 null
                Feature withoutGeometry = table.CreateFeature(
                    new Dictionary<string, object> { ["Name"] = "无几何" }, null);

                var geoJson = new GeoJson();
                string path = Path.Combine(dir.Path, "out.geojson");
                await geoJson.ExportFeatureTableAsync(path, null, [withGeometry, withoutGeometry]);

                Assert.Equal(1, geoJson.SkippedFeatureCount);
                string text = File.ReadAllText(path);
                Assert.Contains("有几何", text);
                Assert.DoesNotContain("无几何", text);
            }
            finally
            {
                table.Close();
            }
        }

        [Fact]
        public async Task AllFeaturesHaveGeometry_ReportsZeroSkipped_D20()
        {
            using var dir = new TestDirectory();
            var (table, _) = await CreateTableAsync(dir);
            try
            {
                Feature feature = table.CreateFeature(
                    new Dictionary<string, object> { ["Name"] = "甲" },
                    new MapPoint(116.39, 39.90, SpatialReferences.Wgs84));

                var geoJson = new GeoJson();
                await geoJson.ExportFeatureTableAsync(Path.Combine(dir.Path, "out.geojson"), null, [feature]);

                Assert.Equal(0, geoJson.SkippedFeatureCount);
            }
            finally
            {
                table.Close();
            }
        }

        [Fact]
        public async Task AllFeaturesEmpty_ProducesEmptyCollection_D20()
        {
            using var dir = new TestDirectory();
            var (table, _) = await CreateTableAsync(dir);
            try
            {
                Feature withoutGeometry = table.CreateFeature(
                    new Dictionary<string, object> { ["Name"] = "无几何" }, null);

                var geoJson = new GeoJson();
                string path = Path.Combine(dir.Path, "empty.geojson");
                await geoJson.ExportFeatureTableAsync(path, null, [withoutGeometry]);

                Assert.Equal(1, geoJson.SkippedFeatureCount);
                string text = File.ReadAllText(path);
                Assert.Contains("\"FeatureCollection\"", text);
                Assert.DoesNotContain("\"Feature\"", text.Replace("\"FeatureCollection\"", ""));
            }
            finally
            {
                table.Close();
            }
        }
    }
}

