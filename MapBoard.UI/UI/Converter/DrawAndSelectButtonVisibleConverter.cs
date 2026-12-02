using MapBoard.Mapping.Model;
using System;
using System.Globalization;
using System.Windows.Data;

namespace MapBoard.UI.Converter
{
    /// <summary>
    /// 绘制选择按钮可见性转换器
    /// </summary>
    public class DrawAndSelectButtonVisibleConverter : IMultiValueConverter
    {
        /// <summary>
        ///
        /// </summary>
        /// <param name="values">0：画板是否处于就绪状态；1：选中的图层</param>
        /// <param name="targetType"></param>
        /// <param name="parameter"></param>
        /// <param name="culture"></param>
        /// <returns></returns>
        public object Convert(object[] values, Type targetType, object parameter, CultureInfo culture)
        {
            // values[0] 可能是 DependencyProperty.UnsetValue：
            // 窗口刚构造、ViewModel 还没建立（B9 起视图的 DataContext 是 VM 而不是自身），
            // 或者路径暂时解析不到时，WPF 会把 UnsetValue 塞进 MultiBinding 的 values。
            // 以前这里直接 (bool)values[0]，一撞上就是 InvalidCastException——
            // 而且它抛在绑定引擎里，Release 由全局处理器接住，Debug 直接终止进程（B9 实测踩到）。
            bool isReady = values.Length > 0 && values[0] is bool ready && ready;
            if (isReady && values.Length > 1 && values[1] is MapLayerInfo layer)
            {
                return layer.IsLoaded && layer.LayerVisible;
            }
            return false;
        }

        public object[] ConvertBack(object value, Type[] targetTypes, object parameter, CultureInfo culture)
        {
            throw new NotImplementedException();
        }
    }
}