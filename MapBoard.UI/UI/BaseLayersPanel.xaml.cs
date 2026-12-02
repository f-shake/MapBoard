using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using MapBoard.UI.Services;
using System.Windows;
using System.Windows.Controls;

namespace MapBoard.UI
{
    /// <summary>
    /// 底图图层面板。状态与列表在 <see cref="BaseLayersPanelViewModel"/>；
    /// 这里只留控件相关的部分：<c>SimpleMode</c> 依赖属性、<c>ListView.ScrollIntoView</c> 与四个事件处理器。
    /// </summary>
    public partial class BaseLayersPanel : UserControlBase
    {
        /// <summary>
        /// 简单视图模式属性
        /// </summary>
        public static DependencyProperty SimpleModeProperty = DependencyProperty.Register(nameof(SimpleMode),
                                                                                          typeof(bool),
                                                                                          typeof(BaseLayersPanel),
                                                                                          new PropertyMetadata(false, new PropertyChangedCallback(OnSimpleModeChanged)));

        public BaseLayersPanel()
        {
            ViewModel = new BaseLayersPanelViewModel(AppServices.GetRequiredService<IBaseLayerService>())
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
            };
            // 必须在 InitializeComponent 之前：XAML 里的绑定直接对着 ViewModel 求值
            DataContext = ViewModel;
            InitializeComponent();
        }

        /// <summary>
        /// 面板的状态与操作。
        /// </summary>
        public BaseLayersPanelViewModel ViewModel { get; }

        /// <summary>
        /// 简单视图模式。启用时，仅显示名称、透明度、可视开关，不可拖动。
        /// </summary>
        /// <remarks>
        /// 仍是依赖属性：宿主 XAML 里写着 <c>SimpleMode="True"</c>（<c>MapViewSidePanel.xaml</c>），
        /// 回调把值转给 ViewModel，由它重建列表。
        /// </remarks>
        public bool SimpleMode
        {
            get => (bool)GetValue(SimpleModeProperty);
            set => SetValue(SimpleModeProperty, value);
        }

        /// <summary>
        /// 将指定项目移动到视图。只能由控件完成，所以留在视图里（设置页新增底图后调用）。
        /// </summary>
        /// <param name="item"></param>
        public void ScrollIntoView(BaseLayerInfo item)
        {
            grd.ScrollIntoView(item);
        }

        /// <summary>
        /// 单击图层高级设置按钮：清空上一次的错误文案
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void AdvancedLayerPropertiesButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.ClearErrorMessage();
        }

        /// <summary>
        /// 单击应用图层高级属性按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void ApplyLayerPropertiesButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.ApplyAdvancedStyles((sender as FrameworkElement)?.DataContext as BaseLayerInfo);
        }

        /// <summary>
        /// 切换底图可见按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void BaseLayerVisibleSwitch_Toggled(object sender, RoutedEventArgs e)
        {
            ViewModel.SetVisible((sender as FrameworkElement)?.DataContext as BaseLayerInfo);
        }

        /// <summary>
        /// 透明度滑动条滑动
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void Slider_ValueChanged(object sender, RoutedPropertyChangedEventArgs<double> e)
        {
            ViewModel.SetOpacity((sender as FrameworkElement)?.DataContext as BaseLayerInfo);
        }

        private static void OnSimpleModeChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
        {
            if (d is BaseLayersPanel panel && panel.ViewModel != null)
            {
                panel.ViewModel.SimpleMode = (bool)e.NewValue;
            }
        }
    }
}
