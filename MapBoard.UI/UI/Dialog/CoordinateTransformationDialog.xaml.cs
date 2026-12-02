using MapBoard.Presentation.ViewModels;
using MapBoard.Wpf.CommonDialog;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 坐标转换对话框。状态在 <see cref="CoordinateTransformationViewModel"/>，这里只有 InitializeComponent。
    /// </summary>
    public partial class CoordinateTransformationDialog : CommonDialog
    {
        public CoordinateTransformationDialog()
        {
            ViewModel = new CoordinateTransformationViewModel();
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态与校验。
        /// </summary>
        public CoordinateTransformationViewModel ViewModel { get; }
    }
}
