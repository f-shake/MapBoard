using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System;
using System.Collections.ObjectModel;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Documents;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 属性表。行集合与保存流程在 <see cref="AttributeTableViewModel"/>；
    /// 这里保留 DataGrid 列生成、关闭询问与窗口级禁用。
    /// </summary>
    public partial class AttributeTableDialog : LayerDialogBase
    {
        public AttributeTableDialog(Window owner, IMapLayerInfo layer, MainMapView mapView, IDialogService dialogService, ILoggerAdapter logger) : base(owner, layer, mapView)
        {
            ViewModel = new AttributeTableViewModel(
                layer,
                mapView.Interaction,
                dialogService,
                logger);
            InitializeComponent();
            DataContext = ViewModel;
            Title = "属性表 - " + layer.Name;
            Width = 800;
            Height = 600;
            mapView.BoardTaskChanged += MapView_BoardTaskChanged;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public AttributeTableViewModel ViewModel { get; }

        /// <summary>
        /// 创建或获取指定图层的属性表对话框。
        /// </summary>
        public static AttributeTableDialog Get(Window owner, IMapLayerInfo layer, MainMapView mapView, DialogFactory dialogFactory)
        {
            return GetInstance(layer, () => dialogFactory.Create<AttributeTableDialog>(owner, layer, mapView));
        }

        /// <summary>
        /// 加载数据。失败时关闭自己并从“每图层单实例”缓存里摘掉，避免留下空白属性表（N2）。
        /// </summary>
        public async Task LoadAsync()
        {
            // 每图层单实例：第二次打开时 VM 已加载过，再建一次列会让字段列翻倍
            if (ViewModel.IsLoaded)
            {
                return;
            }
            try
            {
                await ViewModel.LoadAsync();
            }
            catch
            {
                Close();
                throw;
            }
            BuildColumns();
        }

        /// <summary>
        /// 按首行字段生成表格列。
        /// </summary>
        private void BuildColumns()
        {
            ObservableCollection<FeatureAttributeCollection> attributes = ViewModel.Attributes;
            if (attributes.Count == 0)
            {
                return;
            }
            int column = 0;
            foreach (FeatureAttribute field in attributes[0].Attributes)
            {
                string path = null;
                Binding binding = new Binding();

                switch (field.Type)
                {
                    case FieldInfoType.Integer:
                        path = nameof(field.IntValue);
                        break;

                    case FieldInfoType.Float:
                        path = nameof(field.FloatValue);
                        break;

                    case FieldInfoType.Date:
                        path = nameof(field.DateValue);
                        binding.StringFormat = Parameters.DateFormat;
                        break;

                    case FieldInfoType.DateTime:
                        path = nameof(field.DateTimeValue);
                        binding.StringFormat = Parameters.TimeFormat;
                        break;

                    case FieldInfoType.Text:
                        path = nameof(field.TextValue);
                        break;
                }
                binding.Path = new PropertyPath($"{nameof(FeatureAttributeCollection.Attributes)}[{column}].{path}");
                dg.Columns.Add(new DataGridTextColumn()
                {
                    Header = field.DisplayName,
                    Binding = binding,
                    IsReadOnly = field.Name == Parameters.CreateTimeFieldName || !Layer.CanEdit
                });
                column++;
            }
        }

        /// <summary>
        /// 关闭时退订：图层与主窗口都比本窗口活得久，不退订就会一直被事件链钉住（B7）
        /// </summary>
        protected override void OnClosed(EventArgs e)
        {
            base.OnClosed(e);
            MapView.BoardTaskChanged -= MapView_BoardTaskChanged;
            ViewModel.Dispose();
        }

        /// <summary>
        /// 属性表关闭，检查是否保存
        /// </summary>
        private async void AttributeTableDialog_Closing(object sender, System.ComponentModel.CancelEventArgs e)
        {
            if (closing)
            {
                return;
            }
            if (ViewModel.EditedFeaturesCount > 0)
            {
                e.Cancel = true;
                if (await CommonDialog.ShowYesNoDialogAsync("是否关闭", "当前编辑未保存，是否关闭？"))
                {
                    closing = true;
                    Close();
                }
            }
        }

        /// <summary>
        /// 要素选择
        /// </summary>
        /// <remarks>
        /// 不知道什么原因，用DataGridCheckBoxColumn无法双向绑定IsSelected，
        /// 因此改用更灵活的方式，并且使用单向绑定+事件的方式更新数据
        /// </remarks>
        private async void CheckBox_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as FrameworkElement)?.Tag is not FeatureAttributeCollection attribute)
            {
                return;
            }
            await ViewModel.SetFeatureSelectedAsync(attribute.Feature, (sender as CheckBox).IsChecked == true);
        }

        private void Dg_CellEditEnding(object sender, DataGridCellEditEndingEventArgs e)
        {
            if (e.EditAction == DataGridEditAction.Commit && e.Row.Item is FeatureAttributeCollection attribute)
            {
                ViewModel.MarkEdited(attribute);
                btnSave.IsEnabled = true;
            }
        }

        private async void LocateButton_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as FrameworkElement)?.DataContext is FeatureAttributeCollection attribute)
            {
                await ViewModel.LocateAsync(attribute);
            }
        }

        private void MapView_BoardTaskChanged(object sender, BoardTaskChangedEventArgs e)
        {
            IsEnabled = e.NewTask != BoardTask.Draw;
        }

        /// <summary>
        /// 单击保存按钮
        /// </summary>
        private async void SaveButton_Click(object sender, RoutedEventArgs e)
        {
            btnSave.IsEnabled = false;
            try
            {
                await ViewModel.SaveAsync();
            }
            finally
            {
                btnSave.IsEnabled = ViewModel.EditedFeaturesCount > 0;
            }
        }
    }
}
