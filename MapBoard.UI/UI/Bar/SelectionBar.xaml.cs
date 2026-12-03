using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using FzLib.Programming;
using MapBoard.IO.Formats;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.ViewModels.Bars;
using MapBoard.UI.Dialog;
using MapBoard.UI.Menu;
using MapBoard.Util;
using MapBoard.Wpf;
using MapBoard.Wpf.CommonDialog;
using MapBoard.Wpf.Dialog;
using iNKORE.UI.WPF.Modern.Controls;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;

namespace MapBoard.UI.Bar
{
    /// <summary>
    /// 选择条。按钮可用性与统计文案在 <see cref="SelectionBarViewModel"/>；
    /// 这里保留导出/编辑菜单、复制移动、分割删除与两个吸附浮窗。
    /// </summary>
    public partial class SelectionBar : BarBase
    {
        /// <summary>
        /// 缩略图吸附窗口
        /// </summary>
        private ShowImageDialog imageDialog;

        /// <summary>
        /// 选择要素吸附窗口
        /// </summary>
        private SelectFeatureDialog selectFeatureDialog;

        public SelectionBar()
        {
            InitializeComponent();
        }

        /// <summary>
        /// 条的状态。
        /// </summary>
        public SelectionBarViewModel ViewModel { get; private set; }

        protected override ExpandDirection ExpandDirection => ExpandDirection.Down;

        public override void Initialize()
        {
            ViewModel = new SelectionBarViewModel(MapView.Interaction);
            DataContext = ViewModel;
            ViewModel.OpenStateChanged += ViewModel_OpenStateChanged;
            MapView.Interaction.StateChanged += Interaction_StateChanged;
        }

        private void ViewModel_OpenStateChanged(object sender, EventArgs e)
        {
            if (ViewModel.ShouldBeOpen)
            {
                Expand();
            }
            else
            {
                Collapse();
            }
        }

        private async void Interaction_StateChanged(object sender, InteractionStateChangedEventArgs e)
        {
            ViewModel.Refresh(e);
            if (e.Task != BoardTask.Select)
            {
                await OnSelectingImagePointAsync();
                return;
            }
            LoadSelectFeatureDialog();
            await ViewModel.LoadMessagesAsync();
            await OnSelectingImagePointAsync();
        }

        /// <summary>
        /// 单击导出按钮
        /// </summary>
        private void BtnExportClick(object sender, RoutedEventArgs e)
        {
            IMapLayerInfo layer = MapView.Interaction.SelectedLayer;
            Feature[] features = MapView.Interaction.SelectedFeatures.ToArray();
            FeatureLayerMenuHelper menu = new FeatureLayerMenuHelper(this.GetWindow() as MainWindow, MapView, layer, features, DialogFactory);
            OpenMenus(menu.GetExportMenus(header => $"正在{header}"), sender as UIElement);
        }

        /// <summary>
        /// 单击取消按钮
        /// </summary>
        private void CancelButton_Click(object sender, RoutedEventArgs e)
        {
            _ = MapView.Interaction.ClearSelectionAsync();
        }

        /// <summary>
        /// 单击拷贝按钮
        /// </summary>
        private async void CopyButton_Click(object sender, RoutedEventArgs e)
        {
            bool isMove = (sender as Button)?.Tag as string == "Move";
            // 复制并移动会删要素，必须在复制之前就占住删除闸：
            // 否则闸被占用时会出现“复制成功、源要素没删”的静默错误
            if (isMove && !DeleteOperationGate.TryEnter())
            {
                return;
            }
            try
            {
                MainWindow owner = this.GetWindow() as MainWindow;
                await owner.DoAsync(async () =>
                {
                    IMapLayerInfo source = MapView.Interaction.SelectedLayer;
                    if (source == null)
                    {
                        return;
                    }
                    SelectLayerDialog dialog = DialogFactory.Create<SelectLayerDialog>(
                        MapView.Layers,
                        (MapLayerInfo p) => p.CanEdit && p.GeometryType == source.GeometryType,
                        true);
                    if (await dialog.ShowAsync() == ContentDialogResult.Primary)
                    {
                        await FeatureUtility.CopyToLayerAsync(source, dialog.ViewModel.SelectedLayer, MapView.Interaction.SelectedFeatures);

                        if (isMove)
                        {
                            await FeatureUtility.DeleteAsync(source, MapView.Interaction.SelectedFeatures);
                        }

                        await MapView.Interaction.ClearSelectionAsync();
                    }
                }, "正在复制图形");
            }
            finally
            {
                if (isMove)
                {
                    DeleteOperationGate.Exit();
                }
            }
        }

        /// <summary>
        /// 单击分割按钮
        /// </summary>
        private async void CutButton_Click(object sender, RoutedEventArgs e)
        {
            IMapLayerInfo layer = MapView.Interaction.SelectedLayer;
            if (layer == null)
            {
                return;
            }
            Feature[] features = MapView.Interaction.SelectedFeatures.ToArray();
            Polyline line = await MapView.Interaction.GetPolylineAsync();

            if (line != null)
            {
                MainWindow owner = this.GetWindow() as MainWindow;
                await owner.DoAsync(async () =>
                {
                    var result = await FeatureUtility.CutAsync(layer, features, line);
                    SnakeBar.Show($"已分割为{result.Count}个图形");
                    await MapView.Interaction.ClearSelectionAsync();
                }, "正在分割", true);
            }
        }

        /// <summary>
        /// 单击删除按钮
        /// </summary>
        private async void DeleteButton_Click(object sender, RoutedEventArgs e)
        {
            IMapLayerInfo layer = MapView.Interaction.SelectedLayer;
            if (layer == null)
            {
                return;
            }
            if (!DeleteOperationGate.TryEnter())
            {
                return;
            }
            try
            {
                MainWindow owner = this.GetWindow() as MainWindow;
                await owner.DoAsync(async () =>
                {
                    await FeatureUtility.DeleteAsync(layer, MapView.Interaction.SelectedFeatures.ToArray());
                    await MapView.Interaction.ClearSelectionAsync();
                }, "正在删除", true);
            }
            finally
            {
                DeleteOperationGate.Exit();
            }
        }

        /// <summary>
        /// 单击编辑按钮
        /// </summary>
        private async void EditButton_Click(object sender, RoutedEventArgs e)
        {
            IMapLayerInfo layer = MapView.Interaction.SelectedLayer;
            Feature feature = MapView.Interaction.SelectedFeatures.FirstOrDefault();
            if (layer == null || feature == null)
            {
                return;
            }
            await MapView.Interaction.EditAsync(layer, feature);
        }

        /// <summary>
        /// 单击要素操作按钮
        /// </summary>
        private void FeatureOperationButton_Click(object sender, RoutedEventArgs e)
        {
            if (MapView.Interaction.SelectedLayer is not IMapLayerInfo layer)
            {
                return;
            }
            Feature[] features = MapView.Interaction.SelectedFeatures.ToArray();
            FeatureLayerMenuHelper menu = new FeatureLayerMenuHelper(this.GetWindow() as MainWindow, MapView, layer, features, DialogFactory);
            OpenMenus(menu.GetEditMenus(header => $"正在进行{header}操作"), sender as UIElement);
        }

        /// <summary>
        /// 加载选择要素窗口
        /// </summary>
        private void LoadSelectFeatureDialog()
        {
            int count = MapView.Interaction.SelectedFeatures.Count;
            if (count > 1 && (selectFeatureDialog == null || selectFeatureDialog.IsClosed))
            {
                selectFeatureDialog = DialogFactory.Create<SelectFeatureDialog>(this.GetWindow(), MapView, MapView.Layers);
                selectFeatureDialog.Show();
            }
        }

        /// <summary>
        /// 选择了包含图片的要素
        /// </summary>
        private async Task OnSelectingImagePointAsync()
        {
            IReadOnlyList<Feature> selected = MapView.Interaction.SelectedFeatures;
            if (selected.Count != 1)
            {
                return;
            }
            Feature feature = selected[0];
            if (feature.Attributes.ContainsKey(Photo.ImagePathField))
            {
                string path = feature.GetAttributeValue(Photo.ImagePathField) as string;
                if (path != null && File.Exists(path))
                {
                    if (imageDialog == null || imageDialog.Visibility != Visibility.Visible)
                    {
                        imageDialog = ShowImageDialog.CreateAndShow(this.GetWindow(), MapView, DialogFactory);
                    }
                    await imageDialog.SetImageAsync(path);
                }
            }
        }

        /// <summary>
        /// 打开菜单
        /// </summary>
        private void OpenMenus(IEnumerable<MenuItem> menus, UIElement parent)
        {
            ContextMenu menu = new ContextMenu();

            menus.ForEach(p => menu.Items.Add(p));
            menu.Placement = PlacementMode.Bottom;
            menu.PlacementTarget = parent;
            menu.IsOpen = true;
        }
    }
}
