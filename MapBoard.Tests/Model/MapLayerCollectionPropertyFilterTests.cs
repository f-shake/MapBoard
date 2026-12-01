using MapBoard.Mapping.Model;
using Newtonsoft.Json;
using System;
using System.Reflection;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// D33/D57：只有会写进 layers.json 的属性变化才触发保存。
    /// 判断逻辑是 private static，这里用反射直接验证规则本身，避免“删个要素就整写配置”。
    /// </summary>
    public class MapLayerCollectionPropertyFilterTests
    {
        private sealed class FakeLayer
        {
            public string Name { get; set; } = "图层";

            [JsonIgnore]
            public long NumberOfFeatures => 0;
        }

        private static bool InvokeIsPersistedProperty(object sender, string propertyName)
        {
            MethodInfo method = typeof(MapLayerCollection).GetMethod(
                "IsPersistedProperty",
                BindingFlags.NonPublic | BindingFlags.Static)
                ?? throw new InvalidOperationException("MapLayerCollection.IsPersistedProperty 不存在");
            return (bool)method.Invoke(null, [sender, propertyName]);
        }

        [Fact]
        public void PersistedProperty_NeedsSave()
        {
            Assert.True(InvokeIsPersistedProperty(new FakeLayer(), nameof(FakeLayer.Name)));
        }

        [Fact]
        public void JsonIgnoreProperty_DoesNotNeedSave()
        {
            Assert.False(InvokeIsPersistedProperty(new FakeLayer(), nameof(FakeLayer.NumberOfFeatures)));
        }

        [Fact]
        public void UnknownOrEmptyProperty_IsTreatedAsPersisted()
        {
            // 拿不准时按“需要保存”处理，宁可多写一次也不能丢用户配置
            Assert.True(InvokeIsPersistedProperty(new FakeLayer(), "NotExists"));
            Assert.True(InvokeIsPersistedProperty(new FakeLayer(), null));
        }
    }
}
