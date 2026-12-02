using CsvHelper;
using System;
using System.Globalization;

namespace MapBoard.IO.Formats
{
    /// <summary>
    /// 导出 CSV 时的取值格式化。
    /// </summary>
    /// <remarks>
    /// D41：时间原来以裸对象交给只配了 InvariantCulture 的 <see cref="CsvWriter"/>，导出即丢精度。
    /// 这里把三种时间类型都钉在同一格式上：<see cref="DateTime"/>、<see cref="DateTimeOffset"/>
    /// （移动地理数据库里的日期属性就是它）与 <see cref="DateOnly"/>，并统一用不变文化输出。
    /// </remarks>
    internal static class ExportValueFormatter
    {
        /// <summary>
        /// 日期时间字段的导出格式（带毫秒）。
        /// </summary>
        public const string DateTimeFormat = "yyyy-MM-dd HH:mm:ss.fff";

        /// <summary>
        /// 纯日期字段的导出格式。
        /// </summary>
        public const string DateFormat = "yyyy-MM-dd";

        /// <summary>
        /// 写一个字段；时间类型按固定格式写。
        /// </summary>
        /// <remarks>
        /// <see cref="DateTimeOffset"/> 统一转成本地时间输出：属性表 CSV 是给人看的，本地时间最好读。
        /// 注意这与程序内属性表的显示口径**不一定相同**（那边取的是该偏移下的墙钟时间），
        /// 也与 GeoJSON 不同（那边按 RFC 3339 用 UTC）。三处口径各自有理由，属有意保留的差异。
        /// </remarks>
        public static void WriteField(CsvWriter csv, object value)
        {
            switch (value)
            {
                case DateTime dateTime:
                    csv.WriteField(dateTime.ToString(DateTimeFormat, CultureInfo.InvariantCulture));
                    return;
                case DateTimeOffset dateTimeOffset:
                    csv.WriteField(dateTimeOffset.ToLocalTime().ToString(DateTimeFormat, CultureInfo.InvariantCulture));
                    return;
                case DateOnly date:
                    csv.WriteField(date.ToString(DateFormat, CultureInfo.InvariantCulture));
                    return;
                default:
                    csv.WriteField(value);
                    return;
            }
        }
    }
}
