using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// B6 去 Fody 前后的等价性守卫：钳制、惰性字段、通知时机与序列化产物。
    /// 这些用例锁定的是“Fody 织入出来的可观察行为”，不是 Fody 本身。
    /// </summary>
    public class InpcEquivalenceTests
    {
        private static List<string> RecordNotifications(INotifyPropertyChanged target, Action action)
        {
            List<string> names = new List<string>();
            PropertyChangedEventHandler handler = (sender, e) => names.Add(e.PropertyName);
            target.PropertyChanged += handler;
            try
            {
                action();
            }
            finally
            {
                target.PropertyChanged -= handler;
            }
            return names;
        }

        [Theory]
        [InlineData(-1, 0)]
        [InlineData(0.5, 0.5)]
        [InlineData(2, 1)]
        [InlineData(1, 1)]
        public void LayerDisplay_OpacityIsClampedToUnitRange(double input, double expected)
        {
            LayerDisplay display = new LayerDisplay();
            display.Opacity = input;
            Assert.Equal(expected, display.Opacity);
        }

        [Theory]
        [InlineData(-5, 0)]
        [InlineData(3, 0)]
        [InlineData(2, 2)]
        public void LayerDisplay_RenderingModeOutOfRangeFallsBackToZero(int input, int expected)
        {
            LayerDisplay display = new LayerDisplay();
            display.RenderingMode = input;
            Assert.Equal(expected, display.RenderingMode);
        }

        [Fact]
        public void LayerDisplay_NegativeScaleBecomesZero()
        {
            LayerDisplay display = new LayerDisplay();
            display.MinScale = -3;
            display.MaxScale = -4;
            Assert.Equal(0, display.MinScale);
            Assert.Equal(0, display.MaxScale);
        }

        /// <summary>
        /// 迁移后刻意保留 Fody 的通知条件：比较的是“入参”与当前值，而不是钳制后的值。
        /// 若按钳制后的值比较，双向绑定的输入框在用户填了越界值之后不会回弹
        /// （模型被钳成 0，界面还显示 -5）。
        /// </summary>
        [Fact]
        public void LayerDisplay_ClampedToSameValueStillRaisesNotification()
        {
            LayerDisplay display = new LayerDisplay();
            List<string> names = RecordNotifications(display, () => display.Opacity = 5);

            Assert.Equal(["Opacity"], names);
            Assert.Equal(1, display.Opacity);
        }

        [Fact]
        public void LayerDisplay_RealChangeRaisesExactlyOneNotification()
        {
            LayerDisplay display = new LayerDisplay();
            List<string> names = RecordNotifications(display, () => display.Opacity = 0.25);
            Assert.Equal(["Opacity"], names);
        }

        [Fact]
        public void LabelInfo_NegativeMinScaleBecomesZero()
        {
            LabelInfo label = new LabelInfo();
            label.MinScale = -2;
            Assert.Equal(0, label.MinScale);
        }

        [Fact]
        public void LabelInfo_SettingSameValueRaisesNoNotification()
        {
            LabelInfo label = new LabelInfo();
            List<string> names = RecordNotifications(label, () => label.MinScale = 0);
            Assert.Empty(names);
        }

        [Fact]
        public void LayerInfo_FieldsAreEmptyArrayNotNull()
        {
            LayerInfo layer = new LayerInfo();
            Assert.NotNull(layer.Fields);
            Assert.Empty(layer.Fields);
        }

        [Fact]
        public void LayerInfo_FieldsAssignmentIsNotified()
        {
            LayerInfo layer = new LayerInfo();
            List<string> names = RecordNotifications(layer, () => layer.Fields = [new FieldInfo("A", "甲", FieldInfoType.Text)]);
            Assert.Equal(["Fields"], names);
        }

        [Fact]
        public void LayerInfo_SameNameRaisesNoNotification()
        {
            LayerInfo layer = new LayerInfo() { Name = "图层" };
            List<string> names = RecordNotifications(layer, () => layer.Name = "图层");
            Assert.Empty(names);
        }

        [Fact]
        public void FeatureAttribute_IntValueOnTextFieldThrows()
        {
            FeatureAttribute attribute = new FeatureAttribute() { Type = FieldInfoType.Text };
            Assert.Throws<NotSupportedException>(() => attribute.IntValue = 1);
        }

        [Fact]
        public void FeatureAttribute_EveryTypedSetterRejectsWrongType()
        {
            // 五个 typed 值属性都有“类型不符就抛”的守卫，逐个守一条
            Assert.Throws<NotSupportedException>(() => new FeatureAttribute { Type = FieldInfoType.Text }.IntValue = 1);
            Assert.Throws<NotSupportedException>(() => new FeatureAttribute { Type = FieldInfoType.Text }.FloatValue = 1.5);
            Assert.Throws<NotSupportedException>(() => new FeatureAttribute { Type = FieldInfoType.Text }.DateValue = new DateOnly(2026, 1, 2));
            Assert.Throws<NotSupportedException>(() => new FeatureAttribute { Type = FieldInfoType.Text }.DateTimeValue = new DateTime(2026, 1, 2, 3, 4, 5));
            Assert.Throws<NotSupportedException>(() => new FeatureAttribute { Type = FieldInfoType.Integer }.TextValue = "甲");
        }

        [Fact]
        public void FeatureAttribute_IntValueOnIntegerFieldIsNotifiedExactlyOnce()
        {
            FeatureAttribute attribute = new FeatureAttribute() { Type = FieldInfoType.Integer };
            List<string> names = RecordNotifications(attribute, () => attribute.IntValue = 7);

            // 精确序列：迁移前 Fody 注入 + 手动 Notify 会各发一次，迁移后同一属性只发一次
            Assert.Equal(["IntValue", "Value"], names);
            Assert.Equal(7L, attribute.IntValue);
            Assert.Equal(7L, attribute.Value);
        }

        [Fact]
        public void FeatureAttribute_OtherTypedSettersAlsoNotifyValue()
        {
            FeatureAttribute text = new FeatureAttribute() { Type = FieldInfoType.Text };
            Assert.Equal(["TextValue", "Value"], RecordNotifications(text, () => text.TextValue = "甲"));

            FeatureAttribute number = new FeatureAttribute() { Type = FieldInfoType.Float };
            Assert.Equal(["FloatValue", "Value"], RecordNotifications(number, () => number.FloatValue = 1.5));

            FeatureAttribute date = new FeatureAttribute() { Type = FieldInfoType.Date };
            Assert.Equal(["DateValue", "Value"], RecordNotifications(date, () => date.DateValue = new DateOnly(2026, 1, 2)));

            FeatureAttribute dateTime = new FeatureAttribute() { Type = FieldInfoType.DateTime };
            Assert.Equal(["DateTimeValue", "Value"], RecordNotifications(dateTime, () => dateTime.DateTimeValue = new DateTime(2026, 1, 2, 3, 4, 5)));
        }

        [Fact]
        public void FeatureAttribute_ValueSetterNotifiesValue()
        {
            FeatureAttribute attribute = new FeatureAttribute() { Type = FieldInfoType.Text };
            List<string> names = RecordNotifications(attribute, () => attribute.Value = "abc");
            Assert.Contains("Value", names);
            Assert.Equal("abc", attribute.TextValue);
        }

        [Fact]
        public void LayerCollection_FromFileThenSaveProducesSameBytesAsGolden()
        {
            using TestDirectory dir = new TestDirectory();
            string source = dir.CreateFile("input.json", LayersJsonFixtures.TwoLayers);
            LayerCollection layers = LayerCollection.FromFile(source);
            string path = dir.GetPath("layers.json");
            layers.Save(path);
            string text = File.ReadAllText(path).Replace("\r\n", "\n");
            Assert.Equal(LayersJsonGoldenLength, text.Length);
            Assert.Equal(LayersJsonGoldenSha256, Convert.ToHexString(System.Security.Cryptography.SHA256.HashData(System.Text.Encoding.UTF8.GetBytes(text))));
        }

        /// <summary>
        /// 迁移前（Fody 版本）实际写出的 layers.json 文本的哈希与长度（换行统一为 \n 后计算）。
        /// 去 Fody 之后必须逐字节一致——这个文件是持久化格式，改一个字节都算破坏兼容。
        /// </summary>
        private const int LayersJsonGoldenLength = 1247;

        private const string LayersJsonGoldenSha256 = "567DA889E5D969B1BF53BFAD80F61898878B5D60F3546EA78D74BFCAF0A84214";
    }
}

