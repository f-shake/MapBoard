using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System.Windows;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 缓冲区对话框。业务状态与校验在 <see cref="BufferViewModel"/>，这里只做控件事件桥接。
    /// </summary>
    public partial class BufferDialog : CommonDialog
    {
        public BufferDialog(MapLayerCollection layers)
        {
            ViewModel = new BufferViewModel(layers, AppServices.GetRequiredService<ISettingsService>());
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态与校验。
        /// </summary>
        public BufferViewModel ViewModel { get; }

        private void AddDistanceButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.AddEmptyDistance();
        }

        private void CommonDialog_PrimaryButtonClick(iNKORE.UI.WPF.Modern.Controls.ContentDialog sender, iNKORE.UI.WPF.Modern.Controls.ContentDialogButtonClickEventArgs args)
        {
            if (!ViewModel.Validate())
            {
                args.Cancel = true;
            }
        }
    }
}
