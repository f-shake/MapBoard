using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using System.Diagnostics;
using System.Windows;
using System.Windows.Controls;
using EsriLayerCollection = Esri.ArcGISRuntime.Mapping.LayerCollection;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 导出到新图层对话框。字段映射与校验在 <see cref="ExportLayerViewModel"/>；
    /// 这里保留单元格编辑判定、主按钮的取消桥接与控件防重入。
    /// </summary>
    public partial class ExportLayerDialog : AddLayerDialogBase
    {
        public ExportLayerDialog(MapLayerCollection layers, IMapLayerInfo layer, EsriLayerCollection esriLayers) : base()
        {
            Debug.Assert(layers != null);
            ViewModel = new ExportLayerViewModel(layers, layer, AppServices.GetService<ILoggerAdapter>())
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
            };
            InitializeComponent();
            DataContext = ViewModel;
            EsriLayers = esriLayers;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public ExportLayerViewModel ViewModel { get; }

        /// <summary>
        /// ArcGIS 的图层集合。
        /// </summary>
        public EsriLayerCollection EsriLayers { get; }

        private void AddFieldButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.AddField();
        }

        private void CellEditEnding(object sender, DataGridCellEditEndingEventArgs e)
        {
            if (e.EditAction == DataGridEditAction.Commit
                && e.Column.DisplayIndex == 2
                && e.Row.Item is ExportingFieldInfo field
                && string.IsNullOrEmpty(field.DisplayName))
            {
                field.DisplayName = field.Name;
            }
            IsPrimaryButtonEnabled = ViewModel.ValidateFields();
        }

        private async void CommonDialog_PrimaryButtonClick(iNKORE.UI.WPF.Modern.Controls.ContentDialog sender, iNKORE.UI.WPF.Modern.Controls.ContentDialogButtonClickEventArgs args)
        {
            // 成功不走主按钮关闭：先取消，业务成功后再 Hide()（原行为）
            args.Cancel = true;
            IsEnabled = false;
            try
            {
                if (await ViewModel.CommitAsync())
                {
                    Hide();
                }
            }
            finally
            {
                IsEnabled = true;
            }
        }

        private void CreateTimeMenuItem_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.AddCreateTimeField();
        }

        private void ModifiedTimeMenuItem_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.AddModifiedTimeField();
        }
    }
}
