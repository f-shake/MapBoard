using MapBoard.Presentation.ViewModels;
using MapBoard.Wpf.CommonDialog;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 图形平滑对话框。参数与校验在 <see cref="SmoothViewModel"/>，这里只做按钮桥接。
    /// </summary>
    public partial class SmoothDialog : CommonDialog
    {
        public SmoothDialog()
        {
            ViewModel = new SmoothViewModel();
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态与校验。
        /// </summary>
        public SmoothViewModel ViewModel { get; }

        private void CommonDialog_PrimaryButtonClick(iNKORE.UI.WPF.Modern.Controls.ContentDialog sender, iNKORE.UI.WPF.Modern.Controls.ContentDialogButtonClickEventArgs args)
        {
            if (!ViewModel.Validate())
            {
                args.Cancel = true;
            }
        }
    }
}
