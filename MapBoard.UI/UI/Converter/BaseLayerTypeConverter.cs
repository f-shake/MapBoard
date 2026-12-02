using MapBoard.Model;
using System;
using System.Globalization;
using System.Windows.Data;

namespace MapBoard.UI.Converter
{
    /// <summary>
    /// <see cref="BaseLayerType"/>的描述转换器
    /// </summary>
    public class BaseLayerTypeConverter : IValueConverter
    {
        public static string GetName(BaseLayerType type)
        {
            // 显示名只有一份，在 MapBoard.Model 里；这里转调，避免两处文案各改各的
            return BaseLayerTypeExtensions.GetName(type);
        }

        public object Convert(object value, Type targetType, object parameter, CultureInfo culture)
        {
            return GetName((BaseLayerType)value);
        }

        public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture)
        {
            throw new NotImplementedException();
        }
    }
}