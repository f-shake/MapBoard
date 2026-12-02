using System;
using System.Collections.Generic;

namespace MapBoard.Presentation.Diagnostics
{
    /// <summary>
    /// 崩溃日志节流：同一个异常签名在窗口期内只放行一次。
    /// </summary>
    /// <remarks>
    /// 起因是线上那份日志里，一次 “继续记录轨迹” 的崩溃在几十分钟内写出了 338 个文件 ——
    /// 全局处理器每次都落盘，导致真正有信息量的首条被淹没。这里只做“要不要写”的判断，
    /// 不碰文件、不格式化，方便单测。
    /// </remarks>
    public sealed class CrashLogThrottle
    {
        private readonly Dictionary<string, Entry> entries = new(StringComparer.Ordinal);
        private readonly TimeSpan window;
        private readonly Func<DateTimeOffset> clock;
        private readonly object gate = new();

        /// <param name="window">同一个签名被抑制的时间窗口。</param>
        /// <param name="clock">取当前时间，便于测试注入。</param>
        public CrashLogThrottle(TimeSpan window, Func<DateTimeOffset> clock = null)
        {
            if (window < TimeSpan.Zero)
            {
                throw new ArgumentOutOfRangeException(nameof(window));
            }

            this.window = window;
            this.clock = clock ?? (() => DateTimeOffset.Now);
        }

        /// <summary>
        /// 判断这次是否应当落盘。窗口内重复出现返回 false，并把被抑制的次数累计起来。
        /// </summary>
        public bool ShouldWrite(string signature)
        {
            if (string.IsNullOrEmpty(signature))
            {
                throw new ArgumentException("签名不能为空", nameof(signature));
            }

            var now = clock();
            lock (gate)
            {
                if (entries.TryGetValue(signature, out var entry) && now - entry.Last < window)
                {
                    entry.Suppressed++;
                    entries[signature] = entry;
                    return false;
                }

                entries[signature] = new Entry { Last = now, Suppressed = 0 };
                return true;
            }
        }

        /// <summary>
        /// 这个签名在当前窗口内被抑制了几次。
        /// </summary>
        public int SuppressedCount(string signature)
        {
            lock (gate)
            {
                return entries.TryGetValue(signature, out var entry) ? entry.Suppressed : 0;
            }
        }

        private struct Entry
        {
            public DateTimeOffset Last;
            public int Suppressed;
        }
    }
}
