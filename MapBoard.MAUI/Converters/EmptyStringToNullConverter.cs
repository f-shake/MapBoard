using Microsoft.Maui.Controls;
using System;
using System.Globalization;

namespace MapBoard.Converters
{
    /// <summary>
    /// 把“空字符串”转成 <see langword="null"/>，反向原样返回。
    /// </summary>
    /// <remarks>
    /// 属性编辑用的 <c>Entry.Text</c> 是双向绑定，目标类型是 string，而源属性是
    /// <c>long?</c>/<c>double?</c>/<c>DateTime?</c>。用户把数字框清空时，双向绑定会把
    /// <c>""</c> 写回源属性，MAUI 转换 <c>"" → long?</c> 失败并记一条绑定失败
    /// （B10-E2 口径要求核心流程后 <c>ours=0</c>）。空串先转成 null 后，可空类型就能正常接收。
    /// </remarks>
    public class EmptyStringToNullConverter : IValueConverter
    {
        /// <inheritdoc />
        public object Convert(object value, Type targetType, object parameter, CultureInfo culture)
        {
            return value;
        }

        /// <inheritdoc />
        public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture)
        {
            if (value is string text && string.IsNullOrWhiteSpace(text))
            {
                return null;
            }

            return value;
        }
    }
}
