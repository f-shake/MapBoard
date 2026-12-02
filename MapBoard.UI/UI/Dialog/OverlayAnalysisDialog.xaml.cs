using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System.Windows;
using System.Windows.Controls;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 叠加分析对话框。可选图层与操作在 <see cref="OverlayAnalysisViewModel"/>；
    /// 这里只保留从 RadioButton.Tag 取枚举这一句控件相关的代码。
    /// </summary>
    public partial class OverlayAnalysisDialog : CommonDialog
    {
        public OverlayAnalysisDialog(MapLayerCollection layers, IMapLayerInfo mainLayer)
        {
            ViewModel = new OverlayAnalysisViewModel(layers, mainLayer)
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
            };
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public OverlayAnalysisViewModel ViewModel { get; }

        private void RadioButton_Checked(object sender, RoutedEventArgs e)
        {
            if ((sender as RadioButton)?.Tag is OverlayAnalysisOperation operation)
            {
                ViewModel.Operation = operation;
            }
        }
    }
}
