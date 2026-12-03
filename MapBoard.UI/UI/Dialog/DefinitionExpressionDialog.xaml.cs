using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using System.Windows;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 定义表达式对话框。表达式与写回在 <see cref="DefinitionExpressionViewModel"/>；
    /// 这里只保留关闭窗口与按钮事件桥接。
    /// </summary>
    public partial class DefinitionExpressionDialog : LayerDialogBase
    {
        public DefinitionExpressionDialog(Window owner, IMapLayerInfo layer, MainMapView arcMap, IDialogService dialogService) : base(owner, layer, arcMap)
        {
            ViewModel = new DefinitionExpressionViewModel(layer, dialogService);
            InitializeComponent();
            DataContext = ViewModel;
            Title = "筛选显示图形 - " + layer.Name;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public DefinitionExpressionViewModel ViewModel { get; }

        /// <summary>
        /// 创建或跳转到指定图层的对话框。
        /// </summary>
        public static DefinitionExpressionDialog Get(Window owner, IMapLayerInfo layer, MainMapView mapView, DialogFactory dialogFactory)
        {
            return GetInstance(layer, () => dialogFactory.Create<DefinitionExpressionDialog>(owner, layer, mapView));
        }

        private void ApplyButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Apply();
        }

        private void ClearButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Clear();
        }

        private void OkButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Apply();
            Close();
        }

        private async void BuildSqlButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.BuildSqlAsync();
        }
    }
}
