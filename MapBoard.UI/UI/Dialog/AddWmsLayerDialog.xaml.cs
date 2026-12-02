using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System.Windows;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 新增WMS或WMTS底图。状态与查询在 <see cref="AddWmsLayerViewModel"/>；
    /// 这里只保留主按钮的取消桥接与“查询图层”的防重入。
    /// </summary>
    public partial class AddWmsLayerDialog : AddLayerDialogBase
    {
        public AddWmsLayerDialog(BaseLayerType layerType)
        {
            ViewModel = new AddWmsLayerViewModel(
                layerType,
                AppServices.GetService<ILoggerAdapter>());
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public AddWmsLayerViewModel ViewModel { get; }

        private void CommonDialog_PrimaryButtonClick(iNKORE.UI.WPF.Modern.Controls.ContentDialog sender, iNKORE.UI.WPF.Modern.Controls.ContentDialogButtonClickEventArgs args)
        {
            if (ViewModel.Url == null || ViewModel.WmsLayerName == null)
            {
                args.Cancel = true;
                ViewModel.Message = "请填写图层的完整信息";
            }
        }

        private async void QueryLayersButton_Click(object sender, RoutedEventArgs e)
        {
            IsEnabled = false;
            try
            {
                await ViewModel.QueryLayersAsync();
            }
            finally
            {
                IsEnabled = true;
            }
        }
    }
}
