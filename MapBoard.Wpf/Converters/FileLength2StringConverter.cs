using System;
using System.Globalization;
using System.Windows.Data;

namespace MapBoard.Wpf.Converters
{
    /// <summary>
    /// 将字节（long）转换为合适的文件大小字符串
    /// </summary>
    public class FileLength2StringConverter : IValueConverter
    {
        public object Convert(object value, Type targetType, object parameter, CultureInfo culture)
        {
            return ByteToFitString((long)value);
        }

        public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture)
        {
            throw new NotImplementedException();
        }

        /// <summary>
        /// 字节数转“1024 进制 + 单位”的字符串
        /// </summary>
        /// <remarks>
        /// 原来调用 FzStandardLib 的 <c>NumberConverter.ByteToFitString</c>；那个库在 B5 里要删，
        /// 这里按原实现的语义就地复刻（负数返回空串、1024 进制、每级保留 2 位小数）。
        /// </remarks>
        private static string ByteToFitString(long size, int decimalDigits = 2)
        {
            if (size < 0)
            {
                return "";
            }
            double dSize = size;
            string format = "N" + decimalDigits.ToString();
            if (dSize < 1024)
            {
                return dSize.ToString() + "B";
            }
            dSize /= 1024;
            if (dSize < 1024)
            {
                return dSize.ToString(format) + "KB";
            }
            dSize /= 1024;
            if (dSize < 1024)
            {
                return dSize.ToString(format) + "MB";
            }
            dSize /= 1024;
            if (dSize < 1024)
            {
                return dSize.ToString(format) + "GB";
            }
            dSize /= 1024;
            return dSize.ToString(format) + "TB";
        }
    }
}