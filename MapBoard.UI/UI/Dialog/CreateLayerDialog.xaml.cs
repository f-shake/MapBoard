using Esri.ArcGISRuntime.Geometry;
using FzLib.Programming;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using System;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using EsriLayerCollection = Esri.ArcGISRuntime.Mapping.LayerCollection;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 创建本地矢量图层对话框。字段表与校验在 <see cref="CreateLayerViewModel"/>；
    /// 这里保留控件树的只读设置、单选按钮读取与主按钮的取消桥接。
    /// </summary>
    public partial class CreateLayerDialog : AddLayerDialogBase
    {
        public CreateLayerDialog(MapLayerCollection layers, IMapLayerInfo layer, EsriLayerCollection esriLayers, ISettingsService settings, ILoggerAdapter logger) : base()
        {
            ViewModel = new CreateLayerViewModel(
                layers,
                layer,
                logger)
            {
                Settings = settings,
            };
            InitializeComponent();
            DataContext = ViewModel;
            EsriLayers = esriLayers;
            if (ViewModel.IsEdit)
            {
                Title = "编辑图层属性";
                ApplyEditMode(ViewModel.EditLayer);
            }
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public CreateLayerViewModel ViewModel { get; }

        /// <summary>
        /// ArcGIS 的图层集合（编辑时由调用方传入）。
        /// </summary>
        public EsriLayerCollection EsriLayers { get; }

        /// <summary>
        /// 打开用于创建新图层的对话框。
        /// </summary>
        public static Task OpenCreateDialog<T>(MapLayerCollection layers, DialogFactory dialogFactory) where T : MapLayerInfo
        {
            _ = layers ?? throw new ArgumentNullException(nameof(layers));
            return dialogFactory.Create<CreateLayerDialog>(layers, null, null).ShowAsync();
        }

        /// <summary>
        /// 打开用于编辑已有图层的对话框。
        /// </summary>
        public static Task OpenEditDialog<T>(MapLayerCollection layers, EsriLayerCollection esriLayers, T layer, DialogFactory dialogFactory) where T : IMapLayerInfo
        {
            _ = layers ?? throw new ArgumentNullException(nameof(layers));
            _ = layer ?? throw new ArgumentNullException(nameof(layer));
            return dialogFactory.Create<CreateLayerDialog>(layers, layer, esriLayers).ShowAsync();
        }

        /// <summary>
        /// 编辑已有图层时锁住几何类型与字段结构。
        /// </summary>
        /// <remarks>
        /// 原实现用两个恒真条件（<c>if (true/*...*/)</c>）锁死，复现的是当时的实际行为；
        /// 这里保留“恒锁”，只把注释写清楚，不改成按接口判断（那会改变可编辑范围）。
        /// </remarks>
        private void ApplyEditMode(IMapLayerInfo layer)
        {
            grdType.Children.Cast<RadioButton>().ForEach(p => p.IsChecked = false);
            switch (layer.GeometryType)
            {
                case GeometryType.Point:
                    rbtnPoint.IsChecked = true;
                    break;

                case GeometryType.Polyline:
                    rbtnPolyline.IsChecked = true;
                    break;

                case GeometryType.Polygon:
                    rbtnPolygon.IsChecked = true;
                    break;

                case GeometryType.Multipoint:
                    rbtnMultiPoint.IsChecked = true;
                    break;

                default:
                    throw new NotSupportedException();
            }
            grdType.IsEnabled = false;
            dg.Columns[0].IsReadOnly = true;
            dg.Columns[2].IsReadOnly = true;
            dg.CanUserAddRows = false;
            dg.CanUserDeleteRows = false;
            txtName.IsReadOnly = true;
            stkAddField.Visibility = Visibility.Collapsed;
        }

        private void AddFieldButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.AddField();
        }

        private void CellEditEnding(object sender, DataGridCellEditEndingEventArgs e)
        {
            if (e.EditAction == DataGridEditAction.Commit
                && e.Column.DisplayIndex == 0
                && e.Row.Item is FieldInfo field
                && string.IsNullOrEmpty(field.DisplayName))
            {
                field.DisplayName = field.Name;
            }
            IsPrimaryButtonEnabled = ViewModel.ValidateFields();
        }

        private async void CommonDialog_PrimaryButtonClick(iNKORE.UI.WPF.Modern.Controls.ContentDialog sender, iNKORE.UI.WPF.Modern.Controls.ContentDialogButtonClickEventArgs args)
        {
            // 成功不走主按钮关闭：先取消，业务成功后再 Hide()（原行为，调用方也不看返回值）
            args.Cancel = true;
            IsEnabled = false;
            try
            {
                ViewModel.GeometryType =
                    rbtnPoint.IsChecked == true ? GeometryType.Point
                    : rbtnMultiPoint.IsChecked == true ? GeometryType.Multipoint
                    : rbtnPolygon.IsChecked == true ? GeometryType.Polygon
                    : GeometryType.Polyline;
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
