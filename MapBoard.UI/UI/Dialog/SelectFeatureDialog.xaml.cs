using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using System;
using System.Collections.ObjectModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Input;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 选择要素吸附小窗。行数据与提示在 <see cref="SelectFeatureViewModel"/>；
    /// 这里保留 GridView 列生成、双击缩放与任务切换时关窗。
    /// </summary>
    public partial class SelectFeatureDialog : RightBottomFloatDialogBase
    {
        public SelectFeatureDialog(Window owner, MainMapView mapView, MapLayerCollection layers) : base(owner)
        {
            Selection = mapView.Selection;
            MapView = mapView;
            Layers = layers;
            WindowStartupLocation = WindowStartupLocation.Manual;
            ViewModel = new SelectFeatureViewModel(mapView.Interaction, layers)
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
            };
            // DataContext 要在 InitializeComponent 之前设好：本窗口继承自 WindowBase，构造函数里已经把
            // DataContext 指到了窗口自身，晚设一步的话 XAML 里的 {Binding Settings.Xxx} 会先对着窗口求解一次
            DataContext = ViewModel;
            InitializeComponent();
            ViewModel.RowsRebuilt += ViewModel_RowsRebuilt;
            mapView.Selection.CollectionChanged += Selection_CollectionChanged;
            mapView.BoardTaskChanged += MapView_BoardTaskChanged;

            Selection_CollectionChanged(null, null);
        }

        /// <summary>
        /// 所有图层
        /// </summary>
        public MapLayerCollection Layers { get; }

        /// <summary>
        /// 地图
        /// </summary>
        public MainMapView MapView { get; }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public SelectFeatureViewModel ViewModel { get; }

        /// <summary>
        /// 选择帮助类
        /// </summary>
        public SelectionHelper Selection { get; }

        /// <summary>
        /// 关闭时退订（N3）：本窗口可反复开关，不退订会被选择集合与主窗口事件钉住。
        /// </summary>
        protected override void OnClosed(EventArgs e)
        {
            base.OnClosed(e);
            ViewModel.RowsRebuilt -= ViewModel_RowsRebuilt;
            MapView.Selection.CollectionChanged -= Selection_CollectionChanged;
            MapView.BoardTaskChanged -= MapView_BoardTaskChanged;
        }

        private void Selection_CollectionChanged(object sender, SelectedFeaturesChangedEventArgs e)
        {
            ViewModel.Refresh(Selection.SelectedFeatures);
        }

        private void ViewModel_RowsRebuilt(object sender, EventArgs e)
        {
            RebuildColumns();
        }

        /// <summary>
        /// 按当前行重建 GridView 列。
        /// </summary>
        private void RebuildColumns()
        {
            if (lvw.View is not GridView view)
            {
                return;
            }
            view.Columns.Clear();
            view.Columns.Add(new GridViewColumn() { DisplayMemberBinding = new Binding("Index") });

            ObservableCollection<FeatureSelectionInfo> rows = ViewModel.SelectedFeatures;
            if (rows == null || rows.Count == 0)
            {
                return;
            }
            FeatureAttributeCollection attributes = rows[0].Attributes;
            for (int i = 0; i < attributes.Attributes.Count; i++)
            {
                FeatureAttribute field = attributes.Attributes[i];
                view.Columns.Add(new GridViewColumn()
                {
                    Header = field.DisplayName,
                    DisplayMemberBinding = new Binding($"{nameof(FeatureSelectionInfo.Attributes)}.{nameof(FeatureAttributeCollection.Attributes)}[{i}]")
                });
            }
        }

        private async void ListViewItem_MouseDoubleClick(object sender, MouseButtonEventArgs e)
        {
            if ((e.Source as FrameworkElement)?.DataContext is FeatureSelectionInfo feature)
            {
                await ViewModel.ZoomToAsync(feature);
            }
        }

        /// <summary>
        /// 退出选择要素状态或关闭窗口后，关闭本窗口
        /// </summary>
        private void MapView_BoardTaskChanged(object sender, BoardTaskChangedEventArgs e)
        {
            if (e.NewTask is not BoardTask.Select && !IsClosed)
            {
                Close();
            }
        }
    }
}
