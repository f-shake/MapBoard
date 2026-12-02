using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 字段赋值对话框。由于历史原因，类名与实际作用不完全相同。
    /// 校验与提示在 <see cref="CopyAttributesViewModel"/>。
    /// </summary>
    public partial class CopyAttributesDialog : CommonDialog
    {
        public CopyAttributesDialog(IMapLayerInfo layer)
        {
            ViewModel = new CopyAttributesViewModel(layer, AppServices.GetRequiredService<ILoggerAdapter>());
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态与校验。
        /// </summary>
        public CopyAttributesViewModel ViewModel { get; }

        private void CommonDialog_PrimaryButtonClick(iNKORE.UI.WPF.Modern.Controls.ContentDialog sender, iNKORE.UI.WPF.Modern.Controls.ContentDialogButtonClickEventArgs args)
        {
            ViewModel.Type = (FieldAssignmentType)tab.SelectedIndex;
            if (!ViewModel.Validate())
            {
                args.Cancel = true;
            }
        }
    }
}
