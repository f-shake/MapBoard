using System;
using System.Collections.Generic;
using System.IO;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using Xunit;
using FieldInfo = MapBoard.Model.FieldInfo;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// D48：<see cref="FeatureAttributeCollection.IsSelected"/> 改值必须发通知，否则属性表的复选框永远不跟着地图选择刷新。
    /// </summary>
    public class FeatureAttributeCollectionTests
    {
        private static LayerInfo CreateLayer(params FieldInfo[] fields)
        {
            return new LayerInfo() { Name = "测试图层", Fields = fields };
        }

        [Fact]
        public void IsSelected_RaisesPropertyChanged()
        {
            FeatureAttributeCollection attributes = FeatureAttributeCollection.Empty(
                CreateLayer(new FieldInfo("Name", "名称", FieldInfoType.Text)));
            List<string> names = new List<string>();
            attributes.PropertyChanged += (sender, e) => names.Add(e.PropertyName);

            attributes.IsSelected = true;

            Assert.Contains(nameof(FeatureAttributeCollection.IsSelected), names);
            Assert.True(attributes.IsSelected);
        }

        [Fact]
        public void IsSelected_SameValueRaisesNoNotification()
        {
            FeatureAttributeCollection attributes = FeatureAttributeCollection.Empty(CreateLayer());
            attributes.IsSelected = true;
            List<string> names = new List<string>();
            attributes.PropertyChanged += (sender, e) => names.Add(e.PropertyName);

            attributes.IsSelected = true;

            Assert.Empty(names);
        }

        [Fact]
        public void Feature_NullToNullDoesNotNotify()
        {
            FeatureAttributeCollection attributes = FeatureAttributeCollection.Empty(CreateLayer());
            List<string> names = new List<string>();
            attributes.PropertyChanged += (sender, e) => names.Add(e.PropertyName);

            attributes.Feature = null;

            // 新建集合的 Feature 本来就是 null，再赋 null 不算变化
            Assert.Empty(names);
        }

        [Fact]
        public void Empty_CreatesAttributePerField()
        {
            FeatureAttributeCollection attributes = FeatureAttributeCollection.Empty(CreateLayer(
                new FieldInfo("A", "甲", FieldInfoType.Text),
                new FieldInfo("B", "乙", FieldInfoType.Integer)));

            Assert.Equal(2, attributes.Attributes.Count);
            Assert.Empty(attributes.Attributes[0].ToString());
        }
    }
}

