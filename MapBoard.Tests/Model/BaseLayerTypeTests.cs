using MapBoard.Model;
using System;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// 底图类型是按整数序列化进 config.json 的，枚举成员的数值不能随手改动，
    /// 否则老配置里的底图会被解释成另一种类型。
    /// </summary>
    public class BaseLayerTypeTests
    {
        [Fact]
        public void EnumValues_KeepStableIntegers()
        {
            var values = Enum.GetValues(typeof(BaseLayerType)).Cast<BaseLayerType>().Select(v => (int)v).ToList();

            Assert.Equal([0, 1, 2, 3, 4, 5, 6], values);
        }

        [Fact]
        public void EnumNames_KeepStableOrder()
        {
            var names = Enum.GetNames(typeof(BaseLayerType));

            Assert.Equal(["WebTiledLayer", "RasterLayer", "ShapefileLayer", "TpkLayer", "WmsLayer", "Esri", "WmtsLayer"], names);
        }

        [Fact]
        public void EnumValues_HaveNoDuplicates()
        {
            var values = Enum.GetValues(typeof(BaseLayerType)).Cast<int>().ToList();

            Assert.Equal(values.Count, values.Distinct().Count());
        }
    }
}