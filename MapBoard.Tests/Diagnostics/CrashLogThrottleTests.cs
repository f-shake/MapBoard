using MapBoard.Presentation.Diagnostics;
using System;
using Xunit;

namespace MapBoard.Tests.Diagnostics
{
    /// <summary>
    /// B10.1：崩溃日志节流。线上一次“继续记录轨迹”的崩溃写出了 338 个文件，
    /// 这里守住“同一签名 60 秒只写一份、被抑制的次数可查”。
    /// </summary>
    public class CrashLogThrottleTests
    {
        private static readonly DateTimeOffset Start = new(2026, 12, 2, 10, 0, 0, TimeSpan.Zero);

        [Fact]
        public void ShouldWrite_FirstOccurrence_ReturnsTrue()
        {
            var throttle = new CrashLogThrottle(TimeSpan.FromSeconds(60), () => Start);

            Assert.True(throttle.ShouldWrite("sig-a"));
        }

        [Fact]
        public void ShouldWrite_SameSignatureInsideWindow_ReturnsFalseAndCounts()
        {
            var now = Start;
            var throttle = new CrashLogThrottle(TimeSpan.FromSeconds(60), () => now);

            Assert.True(throttle.ShouldWrite("sig-a"));
            Assert.False(throttle.ShouldWrite("sig-a"));
            Assert.False(throttle.ShouldWrite("sig-a"));

            Assert.Equal(2, throttle.SuppressedCount("sig-a"));
        }

        [Fact]
        public void ShouldWrite_AfterWindow_ReturnsTrueAgain()
        {
            var now = Start;
            var throttle = new CrashLogThrottle(TimeSpan.FromSeconds(60), () => now);

            Assert.True(throttle.ShouldWrite("sig-a"));
            now = now.AddSeconds(61);

            Assert.True(throttle.ShouldWrite("sig-a"));
            Assert.Equal(0, throttle.SuppressedCount("sig-a"));
        }

        [Fact]
        public void ShouldWrite_DifferentSignatures_AreIndependent()
        {
            var now = Start;
            var throttle = new CrashLogThrottle(TimeSpan.FromSeconds(60), () => now);

            Assert.True(throttle.ShouldWrite("sig-a"));
            Assert.True(throttle.ShouldWrite("sig-b"));
            Assert.False(throttle.ShouldWrite("sig-a"));

            Assert.Equal(1, throttle.SuppressedCount("sig-a"));
            Assert.Equal(0, throttle.SuppressedCount("sig-b"));
        }

        [Fact]
        public void ShouldWrite_DifferentSignaturesAtSameInstant_BothWrite()
        {
            var throttle = new CrashLogThrottle(TimeSpan.FromSeconds(60), () => Start);

            Assert.True(throttle.ShouldWrite("x"));
            Assert.True(throttle.ShouldWrite("y"));
        }

        [Fact]
        public void ShouldWrite_EmptySignature_Throws()
        {
            var throttle = new CrashLogThrottle(TimeSpan.FromSeconds(60), () => Start);

            Assert.Throws<ArgumentException>(() => throttle.ShouldWrite(string.Empty));
        }

        [Fact]
        public void Constructor_NegativeWindow_Throws()
        {
            Assert.Throws<ArgumentOutOfRangeException>(() => new CrashLogThrottle(TimeSpan.FromSeconds(-1)));
        }

        [Fact]
        public void SuppressedCount_UnknownSignature_ReturnsZero()
        {
            var throttle = new CrashLogThrottle(TimeSpan.FromSeconds(60), () => Start);

            Assert.Equal(0, throttle.SuppressedCount("never-seen"));
        }
    }
}
