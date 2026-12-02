using System;
using System.Collections.Generic;
using System.IO;
using System.Threading.Tasks;
using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO.Formats;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using Xunit;
using FieldInfo = MapBoard.Model.FieldInfo;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// D40：批量新增要素的时间戳判定。
    /// 原来条件写成 <c>if (true || rebuildFeature)</c>，补时间戳的分支永远走不到。
    /// </summary>
    public class LayerTimeAttributeTests
    {
        private static readonly FieldInfo[] Fields =
        [
            new FieldInfo("Name", "名称", FieldInfoType.Text),
            new FieldInfo("CrtTime", "创建时间", FieldInfoType.DateTime),
            new FieldInfo("MdfTime", "修改时间", FieldInfoType.DateTime),
        ];

        private static async Task<ShapefileFeatureTable> CreateTableAsync(TestDirectory dir)
        {
            ShapefileSkeletonWriter.Write(GeometryType.Point, dir.Path, "time", Fields,
                SpatialReferences.Wgs84.WkText);
            return await ShapefileFeatureTable.OpenAsync(Path.Combine(dir.Path, "time.shp"));
        }

        [Fact]
        public async Task FeatureWithoutCreateTime_TimeFieldToFillIsCreateTime()
        {
            using var dir = new TestDirectory();
            ShapefileFeatureTable table = await CreateTableAsync(dir);
            try
            {
                Feature feature = table.CreateFeature(new Dictionary<string, object> { ["Name"] = "新增" }, null);

                Assert.Equal(Parameters.CreateTimeFieldName, MapLayerInfo.GetTimeFieldToFill(feature));
            }
            finally
            {
                table.Close();
            }
        }

        [Fact]
        public async Task FeatureWithCreateTime_TimeFieldToFillIsModifiedTime()
        {
            using var dir = new TestDirectory();
            ShapefileFeatureTable table = await CreateTableAsync(dir);
            try
            {
                Feature feature = table.CreateFeature(new Dictionary<string, object>
                {
                    ["Name"] = "导入",
                    ["CrtTime"] = new DateTime(2020, 1, 2, 3, 4, 5),
                }, null);

                Assert.Equal(Parameters.ModifiedTimeFieldName, MapLayerInfo.GetTimeFieldToFill(feature));
            }
            finally
            {
                table.Close();
            }
        }

        [Fact]
        public async Task NullCreateTime_CountsAsNewFeature()
        {
            using var dir = new TestDirectory();
            ShapefileFeatureTable table = await CreateTableAsync(dir);
            try
            {
                // 属性里显式写了 CrtTime 但值为 null，等价于没有创建时间
                Feature feature = table.CreateFeature(new Dictionary<string, object>
                {
                    ["Name"] = "空值",
                    ["CrtTime"] = null,
                }, null);

                Assert.Equal(Parameters.CreateTimeFieldName, MapLayerInfo.GetTimeFieldToFill(feature));
            }
            finally
            {
                table.Close();
            }
        }
    }
}


