using System;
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
    /// 新 writer 写出的空骨架必须能被 Esri 真正装载、写入要素并读回。
    /// <para>
    /// 这是 B3 最关键的替代性证明：旧实现靠 Esri 消费自己的骨架，新实现也必须一样。
    /// 测试宿主（net10.0，无窗口）已实测可加载 ArcGIS 原生运行时（B0 探针 + B3 采集确认）。
    /// </para>
    /// </summary>
    public class ShapefileEsriRoundTripTests
    {
        private const string SampleName = "roundtrip";

        private static readonly FieldInfo[] Fields =
        [
            new FieldInfo("Name", "名称", FieldInfoType.Text),
            new FieldInfo("Count", "数量", FieldInfoType.Integer),
        ];

        [Theory]
        [InlineData(GeometryType.Point, 1)]
        [InlineData(GeometryType.Polyline, 3)]
        [InlineData(GeometryType.Polygon, 5)]
        [InlineData(GeometryType.Multipoint, 8)]
        public async Task Skeleton_CanBeOpenedFilledAndReopenedByEsri(GeometryType geometryType, int shapeTypeCode)
        {
            using var directory = new TestDirectory();
            string shpPath = Path.Combine(directory.Path, SampleName + ".shp");
            ShapefileSkeletonWriter.Write(geometryType, directory.Path, SampleName, Fields,
                SpatialReferences.Wgs84.WkText);

            ShapefileFeatureTable table = await ShapefileFeatureTable.OpenAsync(shpPath);
            try
            {
                Assert.Equal(geometryType, table.GeometryType);
                Assert.Contains(table.Fields, p => p.Name == "Name");
                Assert.Contains(table.Fields, p => p.Name == "Count");
                Assert.Empty(await table.QueryFeaturesAsync(new QueryParameters()));

                Feature feature = table.CreateFeature(
                    new Dictionary<string, object> { ["Name"] = "中文属性值", ["Count"] = 42 },
                    CreateGeometry(geometryType));
                await table.AddFeaturesAsync([feature]);

                Envelope extent = await table.QueryExtentAsync(new QueryParameters());
                Assert.NotNull(extent);
            }
            finally
            {
                table.Close();
            }

            // 重新打开：要素与属性确实落到了磁盘上，且类型字节没有被 Esri 改回去
            ShapefileFeatureTable reopened = await ShapefileFeatureTable.OpenAsync(shpPath);
            try
            {
                var features = (await reopened.QueryFeaturesAsync(new QueryParameters())).ToList();
                Assert.Single(features);
                Assert.Equal("中文属性值", (string)features[0].GetAttributeValue("Name"));
                Assert.Equal(42, Convert.ToInt32(features[0].GetAttributeValue("Count")));
            }
            finally
            {
                reopened.Close();
            }

            Assert.Equal(shapeTypeCode, File.ReadAllBytes(shpPath)[32]);
            Assert.Equal(shapeTypeCode, File.ReadAllBytes(Path.Combine(directory.Path, SampleName + ".shx"))[32]);
        }

        [Fact]
        public async Task UpdateExtent_WritesSameLittleEndianBoundingBoxIntoShpAndShx()
        {
            using var directory = new TestDirectory();
            string shpPath = Path.Combine(directory.Path, SampleName + ".shp");
            string shxPath = Path.Combine(directory.Path, SampleName + ".shx");
            ShapefileSkeletonWriter.Write(GeometryType.Point, directory.Path, SampleName, Fields,
                SpatialReferences.Wgs84.WkText);

            // 故意写一个和要素范围无关的包围盒，确认写进去的确实是传入值、且是小端
            Envelope expected = new(-1, -2, 3, 4, SpatialReferences.Wgs84);
            await Shapefile.UpdateExtentAsync(shpPath, expected);

            byte[] shpHeader = File.ReadAllBytes(shpPath);
            Assert.Equal(-1, BitConverter.ToDouble(shpHeader, 36), 6);
            Assert.Equal(-2, BitConverter.ToDouble(shpHeader, 44), 6);
            Assert.Equal(3, BitConverter.ToDouble(shpHeader, 52), 6);
            Assert.Equal(4, BitConverter.ToDouble(shpHeader, 60), 6);

            // 规范要求 .shp 与 .shx 的头部一致；只写 .shp 会让 GDAL/QGIS 把范围读成 (0,0)（D61）
            byte[] shxHeader = File.ReadAllBytes(shxPath);
            Assert.Equal(shpHeader[36..68], shxHeader[36..68]);
        }

        private static Geometry CreateGeometry(GeometryType geometryType)
        {
            const double x = 120.25;
            const double y = 30.25;
            SpatialReference wgs84 = SpatialReferences.Wgs84;
            return geometryType switch
            {
                GeometryType.Point => new MapPoint(x, y, wgs84),
                GeometryType.Multipoint => new Multipoint(
                [
                    new MapPoint(x, y, wgs84),
                    new MapPoint(x + 0.01, y + 0.01, wgs84),
                ]),
                GeometryType.Polyline => new Polyline(
                [
                    new MapPoint(x, y, wgs84),
                    new MapPoint(x + 0.1, y + 0.1, wgs84),
                ]),
                GeometryType.Polygon => new Polygon(
                [
                    new MapPoint(x, y, wgs84),
                    new MapPoint(x + 0.1, y, wgs84),
                    new MapPoint(x + 0.1, y + 0.1, wgs84),
                    new MapPoint(x, y + 0.1, wgs84),
                    new MapPoint(x, y, wgs84),
                ]),
                _ => throw new NotSupportedException(geometryType.ToString()),
            };
        }
    }
}
