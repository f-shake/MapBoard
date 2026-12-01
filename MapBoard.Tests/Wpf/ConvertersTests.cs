using MapBoard.Wpf.Converters;
using System;
using System.Collections;
using System.Collections.Generic;
using System.ComponentModel;
using System.Globalization;
using System.Windows;
using Xunit;

namespace MapBoard.Tests.Wpf
{
    /// <summary>
    /// 搬入的转换器：B5 只换了命名空间与目标 UI 库，转换语义必须逐条不变
    /// </summary>
    public class ConvertersTests
    {
        private static readonly CultureInfo Culture = CultureInfo.InvariantCulture;

        private enum Sample
        {
            [Description("中文说明")]
            WithDescription,

            WithoutDescription,
        }

        private static object Convert(object converter, object value, Type targetType, object parameter = null)
        {
            return ((System.Windows.Data.IValueConverter)converter).Convert(value, targetType, parameter, Culture);
        }

        [Theory]
        [InlineData(true, Visibility.Visible)]
        [InlineData(false, Visibility.Collapsed)]
        public void Bool2Visibility_DefaultMode(bool value, Visibility expected)
        {
            var converter = new Bool2VisibilityConverter();

            Assert.Equal(expected, Convert(converter, value, typeof(Visibility)));
        }

        [Fact]
        public void Bool2Visibility_FlagHIdesInsteadOfCollapsing()
        {
            var converter = new Bool2VisibilityConverter();

            Assert.Equal(Visibility.Hidden, Convert(converter, false, typeof(Visibility), "h"));
        }

        [Fact]
        public void Bool2Visibility_FlagIInverts()
        {
            var converter = new Bool2VisibilityConverter();

            Assert.Equal(Visibility.Visible, Convert(converter, false, typeof(Visibility), "i"));
        }

        [Fact]
        public void Bool2Visibility_RejectsNonBooleanValue()
        {
            var converter = new Bool2VisibilityConverter();

            Assert.Throws<ArgumentException>(() => Convert(converter, "不是布尔", typeof(Visibility)));
        }

        [Theory]
        [InlineData("有值", true)]
        [InlineData("", false)]
        [InlineData(null, false)]
        public void NotNull_ReturnsBooleanForBooleanTarget(string value, bool expected)
        {
            var converter = new NotNullConverter();

            Assert.Equal(expected, Convert(converter, value, typeof(bool)));
        }

        [Fact]
        public void NotNull_SupportsVisibilityTarget()
        {
            var converter = new NotNullConverter();

            Assert.Equal(Visibility.Visible, Convert(converter, "有值", typeof(Visibility)));
            Assert.Equal(Visibility.Collapsed, Convert(converter, null, typeof(Visibility)));
        }

        [Fact]
        public void NotNull_ThrowsForUnsupportedTargetType()
        {
            var converter = new NotNullConverter();

            Assert.Throws<ArgumentException>(() => Convert(converter, "有值", typeof(string)));
        }

        [Fact]
        public void Equal_ComparesByString()
        {
            var converter = new EqualConverter();

            Assert.Equal(true, Convert(converter, 3, typeof(bool), "3"));
            Assert.Equal(false, Convert(converter, 3, typeof(bool), "4"));
        }

        [Fact]
        public void Equal_SupportsEndFlags()
        {
            var converter = new EqualConverter();

            Assert.Equal(Visibility.Hidden, Convert(converter, 3, typeof(Visibility), "4#h#"));
            Assert.Equal(true, Convert(converter, 3, typeof(bool), "4#i#"));
        }

        [Fact]
        public void Equal_ThrowsWithoutParameter()
        {
            var converter = new EqualConverter();

            Assert.Throws<ArgumentNullException>(() => Convert(converter, 3, typeof(bool)));
        }

        [Fact]
        public void InverseBool_FlipsValue()
        {
            var converter = new InverseBoolConverter();

            Assert.Equal(false, Convert(converter, true, typeof(bool)));
            Assert.Equal(true, Convert(converter, false, typeof(bool)));
        }

        [Fact]
        public void InverseBool_RejectsNonBooleanValue()
        {
            var converter = new InverseBoolConverter();

            Assert.Throws<ArgumentException>(() => Convert(converter, 1, typeof(bool)));
        }

        [Fact]
        public void Description_ReadsDescriptionAttribute()
        {
            var converter = new DescriptionConverter();

            Assert.Equal("中文说明", Convert(converter, Sample.WithDescription, typeof(string)));
            Assert.Equal("WithoutDescription", Convert(converter, Sample.WithoutDescription, typeof(string)));
        }

        [Fact]
        public void Description_NullBecomesUnsetValue()
        {
            var converter = new DescriptionConverter();

            Assert.Equal(DependencyProperty.UnsetValue, Convert(converter, null, typeof(string)));
        }

        [Fact]
        public void CountMoreThanZero_UsesCollectionCount()
        {
            var converter = new CountMoreThanZeroConverter();

            Assert.Equal(true, Convert(converter, new List<int> { 1 }, typeof(bool)));
            Assert.Equal(false, Convert(converter, new List<int>(), typeof(bool)));
        }

        [Fact]
        public void CountMoreThanZero_WorksOnNonCollectionEnumerable()
        {
            var converter = new CountMoreThanZeroConverter();

            Assert.Equal(true, Convert(converter, new NonCollectionEnumerable(1), typeof(bool)));
            Assert.Equal(false, Convert(converter, new NonCollectionEnumerable(), typeof(bool)));
        }

        [Fact]
        public void CountMoreThanZero_SupportsInverseFlagForVisibility()
        {
            var converter = new CountMoreThanZeroConverter();

            Assert.Equal(Visibility.Collapsed, Convert(converter, new List<int> { 1 }, typeof(Visibility), "i"));
        }

        [Fact]
        public void FileLength2String_UsesCurrentCultureLikeTheOriginal()
        {
            // 原实现（FzStandardLib 的 NumberConverter.ByteToFitString）用 ToString("N2")，取决于当前区域；
            // 这里复刻时保持同样语义，所以期望值也按当前区域算，不写死成 "1.00KB"（那在 de-DE 会假红）。
            var converter = new FileLength2StringConverter();

            Assert.Equal("0B", Convert(converter, 0L, typeof(string)));
            Assert.Equal("1023B", Convert(converter, 1023L, typeof(string)));
            Assert.Equal("", Convert(converter, -1L, typeof(string)));

            Assert.Equal(1d.ToString("N2") + "KB", Convert(converter, 1024L, typeof(string)));
            Assert.Equal(1d.ToString("N2") + "MB", Convert(converter, 1024L * 1024, typeof(string)));
            Assert.Equal(1d.ToString("N2") + "GB", Convert(converter, 1024L * 1024 * 1024, typeof(string)));
            Assert.Equal(1d.ToString("N2") + "TB", Convert(converter, 1024L * 1024 * 1024 * 1024, typeof(string)));
        }

        /// <summary>
        /// 只实现 IEnumerable 的集合，用来覆盖转换器的第二条分支
        /// </summary>
        private sealed class NonCollectionEnumerable : IEnumerable
        {
            private readonly object[] items;

            public NonCollectionEnumerable(params object[] items)
            {
                this.items = items;
            }

            public IEnumerator GetEnumerator()
            {
                return items.GetEnumerator();
            }
        }
    }
}
