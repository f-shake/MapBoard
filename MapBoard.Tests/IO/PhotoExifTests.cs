using MetadataExtractor;
using System;
using System.Collections.Generic;
using System.Reflection;
using Xunit;
using Rational = MetadataExtractor.Rational;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// D12：EXIF 的度分秒换算与 S/W 方向引用。
    /// 端到端（真图 → 导入 → 位置）需要真实带 GPS 的样例图片，属手测项；
    /// 这里直接测私有的换算与方向判定，把最容易出错的算术钉住。
    /// </summary>
    public class PhotoExifTests
    {
        private static readonly Type PhotoType = typeof(MapBoard.IO.Formats.Photo);

        private static double InvokeGetDegree(params Rational[] rationals)
        {
            MethodInfo method = PhotoType.GetMethod("GetDegree", BindingFlags.NonPublic | BindingFlags.Static);
            Assert.NotNull(method);
            try
            {
                return (double)method.Invoke(null, [rationals]);
            }
            catch (TargetInvocationException ex) when (ex.InnerException != null)
            {
                throw ex.InnerException;
            }
        }

        private static bool InvokeIsNegativeReference(string reference)
        {
            MethodInfo method = PhotoType.GetMethod("IsNegativeReference", BindingFlags.NonPublic | BindingFlags.Static);
            Assert.NotNull(method);
            return (bool)method.Invoke(null, [reference]);
        }

        [Fact]
        public void GetDegree_UsesDenominatorForEveryComponent_D12()
        {
            // 116°23'29.7" —— 度与秒的分母都不是 1，原实现只对秒除了分母
            Rational[] rationals =
            [
                new Rational(1160, 10),
                new Rational(23, 1),
                new Rational(297, 10),
            ];

            double degree = InvokeGetDegree(rationals);

            double expected = 116 + 23 / 60.0 + 29.7 / 3600.0;
            Assert.Equal(expected, degree, 9);
        }

        [Fact]
        public void GetDegree_WholeDegree_IsExact()
        {
            Rational[] rationals =
            [
                new Rational(39, 1),
                new Rational(54, 1),
                new Rational(30, 1),
            ];

            Assert.Equal(39 + 54 / 60.0 + 30 / 3600.0, InvokeGetDegree(rationals), 9);
        }

        [Fact]
        public void GetDegree_ZeroDenominator_DoesNotProduceInfinity()
        {
            // 损坏的 EXIF 可能给出分母 0；不能算出 Infinity 或 NaN 污染坐标
            Rational[] rationals =
            [
                new Rational(116, 0),
                new Rational(0, 1),
                new Rational(0, 1),
            ];

            double degree = InvokeGetDegree(rationals);

            Assert.False(double.IsInfinity(degree));
            Assert.False(double.IsNaN(degree));
            Assert.Equal(0, degree, 9);
        }

        [Fact]
        public void GetDegree_WrongComponentCount_Throws()
        {
            Assert.Throws<ArgumentException>(() => InvokeGetDegree(new Rational(1, 1)));
        }

        [Theory]
        [InlineData("S", true)]
        [InlineData("s", true)]
        [InlineData("W", true)]
        [InlineData("N", false)]
        [InlineData("E", false)]
        [InlineData(" S ", true)]
        [InlineData(null, false)]
        [InlineData("", false)]
        [InlineData("   ", false)]
        public void IsNegativeReference_MatchesSouthAndWest(string reference, bool expected)
        {
            Assert.Equal(expected, InvokeIsNegativeReference(reference));
        }
    }
}
