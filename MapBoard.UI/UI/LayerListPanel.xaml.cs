using GongSolutions.Wpf.DragDrop;
using iNKORE.UI.WPF.Modern.Controls;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using MapBoard.UI.Menu;
using MapBoard.UI.Services;
using MapBoard.Wpf;
using ListViewItem = System.Windows.Controls.ListViewItem;
using MapBoard.Wpf.CommonDialog;
using System;
using System.Collections;
using System.Collections.Generic;
using System.ComponentModel;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Input;
using System.Windows.Media;

namespace MapBoard.UI
{
    /// <summary>
    /// 图层列表。状态、合成列表（真实图层 + 加载失败占位）、选中同步、分组都在
    /// <see cref="LayerListPanelViewModel"/>；这里只保留控件操作。
    /// </summary>
    public partial class LayerListPanel : UserControlBase, IDropTarget
    {
        /// <summary>
        /// 是否正在由视图回写选中项（避免 SelectionChanged 与 VM 互相触发）。
        /// </summary>
        private bool changingSelection;

        /// <summary>
        /// 帮助类。
        /// </summary>
        private LayerListPanelHelper layerListHelper;

        /// <summary>
        /// 当前宿主窗口；Loaded 时记下来，Unloaded 时用它退订 SizeChanged。
        /// </summary>
        private Window hostWindow;

        public LayerListPanel()
        {
            // UserControlBase 的构造函数会把 DataContext 设成控件自身，而本面板的绑定全在 VM 上。
            // 在 InitializeComponent 之前置空，避免解析 XAML 时按控件自身去解析 Items/Groups/ViewType
            // 这些已经搬走的属性，往绑定错误基线里加噪音。
            DataContext = null;
            InitializeComponent();
        }

        /// <summary>
        /// 面板的状态。
        /// </summary>
        public LayerListPanelViewModel ViewModel { get; private set; }

        /// <summary>
        /// 地图。
        /// </summary>
        public MainMapView MapView { get; private set; }

        /// <summary>
        /// 共享依赖集合（XAML 实例化，由主窗口 Initialize 转交）。
        /// </summary>
        private MapViewPanelServices services;

        /// <summary>
        /// 图层集合（拖放、占位删除后保存用）。
        /// </summary>
        public MapLayerCollection Layers => MapView?.Layers;

        /// <summary>
        /// 初始化。
        /// </summary>
        public void Initialize(MainMapView mapView, MapViewPanelServices services)
        {
            if (mapView == null)
            {
                throw new ArgumentNullException(nameof(mapView));
            }
            MapView = mapView;
            this.services = services ?? throw new ArgumentNullException(nameof(services));
            ViewModel = new LayerListPanelViewModel(
                mapView.Layers,
                services.Settings,
                services.Logger);
            ViewModel.PropertyChanged += ViewModel_PropertyChanged;
            DataContext = ViewModel;
            SetListDataTemplate();
            UpdateView();
            SyncSelectionFromViewModel();
            //初始化图层列表相关操作
            layerListHelper = new LayerListPanelHelper(dataGrid, this.GetWindow() as MainWindow, mapView, services.Settings, services.FolderPaths, services.DialogFactory, services);
        }

        /// <summary>
        /// 卸载后又重新加载时，把 ViewModel 与列表重新接起来（<see cref="LayerListPanel_Unloaded"/> 会把它们清空）。
        /// </summary>
        private void RepostViewModelIfNeeded()
        {
            if (ViewModel != null || MapView == null)
            {
                return;
            }
            ViewModel = new LayerListPanelViewModel(
                MapView.Layers,
                services.Settings,
                services.Logger);
            ViewModel.PropertyChanged += ViewModel_PropertyChanged;
            DataContext = ViewModel;
            SetListDataTemplate();
            UpdateView();
            SyncSelectionFromViewModel();
            layerListHelper = new LayerListPanelHelper(dataGrid, this.GetWindow() as MainWindow, MapView, services.Settings, services.FolderPaths, services.DialogFactory, services);
        }

        /// <summary>
        /// 拖放以改变图层顺序，在拖放过程中触发。
        /// </summary>
        void IDropTarget.DragOver(IDropInfo dropInfo)
        {
            if (MapView == null || ViewModel == null)
            {
                return;
            }
            if (MapView.CurrentTask != BoardTask.Ready //需要在没有选择或绘制时
                || ViewModel.ViewType == 2             //类型视图不能改，拖动无意义
                || dropInfo.TargetItem is UnloadedLayerEntry) // 占位项不能作为拖放目标
            {
                return;
            }
            object dragged = dropInfo.Data is IList list && list.Count > 0 ? list[0] : dropInfo.Data;
            if (dragged is not IMapLayerInfo)// 占位项不能被拖动
            {
                return;
            }
            if (ViewModel.ViewType == 1)
            {
                // 组别视图：拖到哪个分组上就改到哪个组，不处理组内排序
                if (dropInfo.TargetGroup == null)
                {
                    return;
                }
                dropInfo.Effects = DragDropEffects.Move;
                dropInfo.DropTargetAdorner = null;
                return;
            }
            if (ReferenceEquals(dropInfo.TargetItem, dropInfo.Data))//拖放后顺序不会发生改变
            {
                return;
            }

            dropInfo.Effects = DragDropEffects.Move;
            dropInfo.DropTargetAdorner = DropTargetAdorners.Insert;
        }

        /// <summary>
        /// 拖放以改变图层顺序或分组，在鼠标释放中触发。
        /// </summary>
        void IDropTarget.Drop(IDropInfo dropInfo)
        {
            if (MapView == null || ViewModel == null)
            {
                return;
            }
            if (dropInfo.TargetItem is UnloadedLayerEntry || dropInfo.Data is UnloadedLayerEntry)
            {
                return;
            }

            // 多选里可能混着占位项，只处理真实图层
            List<IMapLayerInfo> draggedLayers = dropInfo.Data switch
            {
                IMapLayerInfo layer => [layer],
                IList list => list.OfType<IMapLayerInfo>().ToList(),
                _ => [],
            };
            if (draggedLayers.Count == 0)
            {
                return;
            }

            if (ViewModel.ViewType == 1)
            {
                // 组别视图：改组而不是改顺序
                if (dropInfo.TargetGroup == null)
                {
                    return;
                }
                string targetGroup = dropInfo.TargetGroup.Name as string;
                if (string.IsNullOrEmpty(targetGroup))
                {
                    targetGroup = null;
                }
                foreach (IMapLayerInfo layer in draggedLayers)
                {
                    layer.Group = targetGroup;
                }
                // 分组是按 Group 分出来的，改完要刷一次才会换组
                RefreshGrouping();
                return;
            }

            List<int> oldIndexs = draggedLayers.Select(Layers.IndexOf).ToList();
            if (oldIndexs.Count == 0 || oldIndexs.Any(p => p < 0))
            {
                return;
            }

            // dropInfo.InsertIndex 是合成列表（含占位项）里的位置，MapLayerCollection.Move 要的是
            // 真实图层里的位置，所以要先找到插入点之后的第一个真实图层作为锚点。
            Layers.Move(oldIndexs, GetLayersInsertIndex(dropInfo.InsertIndex));
        }

        /// <summary>
        /// 单击分组可见多选框。
        /// </summary>
        private void CheckBox_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as FrameworkElement)?.DataContext is GroupInfo group && ViewModel != null)
            {
                ViewModel.SetGroupVisible(group);
            }
        }

        /// <summary>
        /// 把合成列表里的插入位置换算成真实图层里的插入位置。
        /// </summary>
        private int GetLayersInsertIndex(int itemsInsertIndex)
        {
            int start = itemsInsertIndex < 0 ? 0 : itemsInsertIndex;
            for (int i = start; i < ViewModel.Items.Count; i++)
            {
                if (ViewModel.Items[i] is IMapLayerInfo layer)
                {
                    return Layers.IndexOf(layer);
                }
            }
            return Layers.Count;
        }

        /// <summary>
        /// 加载完成后，增加尺寸响应，更新视图。
        /// </summary>
        private void LayerListPanel_Loaded(object sender, RoutedEventArgs e)
        {
            // Unloaded 里把 ViewModel 释放并置空了，而 Loaded/Unloaded 在 WPF 里可以成对多次
            // （将来宿主换成 TabControl、或内容被换出再换回）：不重建的话列表会永久空白，
            // 而且没有任何报错——拖放、右键菜单全被 null 检查静默吞掉。
            RepostViewModelIfNeeded();
            hostWindow = this.GetWindow();
            if (hostWindow != null)
            {
                hostWindow.SizeChanged -= HostWindow_SizeChanged;
                hostWindow.SizeChanged += HostWindow_SizeChanged;
                UpdateLayout(hostWindow.ActualHeight);
            }
            else
            {
                UpdateLayout(ActualHeight);
            }
        }

        /// <summary>
        /// 卸载时退订设置与图层集合的事件（L2）。
        /// </summary>
        private void LayerListPanel_Unloaded(object sender, RoutedEventArgs e)
        {
            if (hostWindow != null)
            {
                hostWindow.SizeChanged -= HostWindow_SizeChanged;
                hostWindow = null;
            }
            if (ViewModel != null)
            {
                ViewModel.PropertyChanged -= ViewModel_PropertyChanged;
                ViewModel.Dispose();
                ViewModel = null;
            }
            layerListHelper = null;
            DataContext = null;
        }

        /// <summary>
        /// 图层项右键按下：先选中被点的那一行。占位项的「删除」菜单要靠
        /// <c>SelectedItem</c> 认出来；真实图层也不会再对着上一次的选中项弹菜单。
        /// </summary>
        private void ListItemPreviewMouseRightButtonDown(object sender, MouseButtonEventArgs e)
        {
            if (e.OriginalSource is not DependencyObject source)
            {
                return;
            }
            if (ItemsControl.ContainerFromElement(dataGrid, source) is not ListViewItem item)
            {
                return;
            }
            // 已经是选中项（尤其是多选中的一项）时不要破坏多选
            if (!item.IsSelected)
            {
                dataGrid.SelectedItem = item.DataContext;
            }
        }

        /// <summary>
        /// 图层项右键，用于显示菜单。
        /// </summary>
        private void ListItemPreviewMouseRightButtonUp(object sender, MouseButtonEventArgs e)
        {
            if (MapView == null || ViewModel == null || MapView.CurrentTask != BoardTask.Ready)
            {
                return;
            }
            if (e.OriginalSource is not DependencyObject source
                || ItemsControl.ContainerFromElement(dataGrid, source) is not ListViewItem)
            {
                layerListHelper?.ShowEmptyContextMenu();
                return;
            }
            layerListHelper?.ShowContextMenu();
        }

        /// <summary>
        /// 单击图层列表顶部的图层名，打开图层属性对话框。
        /// </summary>
        private async void LayerName_MouseLeftButtonUp(object sender, MouseButtonEventArgs e)
        {
            if (MapView == null || layerListHelper == null || ViewModel == null
                || MapView.CurrentTask != BoardTask.Ready)
            {
                return;
            }
            if (dataGrid.SelectedItems.Count != 1
                || dataGrid.SelectedItem is not IMapLayerInfo layer
                || !layer.IsLoaded)
            {
                return;
            }
            try
            {
                await layerListHelper.EditLayerAsync(layer);
            }
            catch (Exception ex)
            {
                App.Log.Error("打开图层属性失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "打开图层属性失败");
            }
        }

        /// <summary>
        /// 选中的图层变化事件。列表的选中项不绑定，由这里转交 VM 做双向同步。
        /// </summary>
        private void SelectedLayer_Changed(object sender, SelectionChangedEventArgs e)
        {
            if (changingSelection || ViewModel == null || MapView == null)
            {
                return;
            }
            if (MapView.CurrentTask != BoardTask.Ready
                && e.RemovedItems.Count > 0
                && dataGrid.Items.Contains(e.RemovedItems[0]))// 合成列表重建时被移除的项不能再选回去
            {
                dataGrid.SelectionChanged -= SelectedLayer_Changed;
                try
                {
                    dataGrid.SelectedItem = e.RemovedItems[0];
                }
                finally
                {
                    dataGrid.SelectionChanged += SelectedLayer_Changed;
                }
            }

            changingSelection = true;
            try
            {
                // 多选或占位项都会被 VM 视为“没有当前图层”；占位项本身允许保留高亮，方便右键删除
                ViewModel.SetSelection(dataGrid.SelectedItems);
            }
            finally
            {
                changingSelection = false;
            }

            if (dataGrid.SelectedItem is IMapLayerInfo selected && ReferenceEquals(ViewModel.SelectedItem, selected))
            {
                dataGrid.ScrollIntoView(selected);
            }
        }

        /// <summary>
        /// 设置列表的模板，普通或简洁模式。
        /// </summary>
        private void SetListDataTemplate()
        {
            if (dataGrid == null)
            {
                return;
            }
            dataGrid.ItemTemplateSelector = new LayerItemTemplateSelector
            {
                IsCompact = ViewModel?.UseCompactLayerList ?? false,
                NormalTemplate = FindResource("dtNormal") as DataTemplate,
                CompactTemplate = FindResource("dtCompact") as DataTemplate,
                UnloadedNormalTemplate = FindResource("dtUnloadedNormal") as DataTemplate,
                UnloadedCompactTemplate = FindResource("dtUnloadedCompact") as DataTemplate,
            };
            if (ViewModel != null)
            {
                // 容器不会因为换了选择器就自动按新模板重建，刷一次视图强制重建
                CollectionViewSource.GetDefaultView(ViewModel.Items).Refresh();
                SyncSelectionFromViewModel();
            }
        }

        /// <summary>
        /// 把 VM 的选中项同步回列表。
        /// </summary>
        private void SyncSelectionFromViewModel()
        {
            if (changingSelection || ViewModel == null)
            {
                return;
            }
            if (ViewModel.SelectedItem is not IMapLayerInfo layer)
            {
                // 占位行允许保留高亮；多选时也不主动清空列表的选中
                return;
            }
            changingSelection = true;
            try
            {
                if (!ReferenceEquals(dataGrid.SelectedItem, layer))
                {
                    dataGrid.SelectedItem = layer;
                }
                dataGrid.ScrollIntoView(layer);
            }
            finally
            {
                changingSelection = false;
            }
        }

        /// <summary>
        /// 单击分组标签。
        /// </summary>
        private void TextBlock_MouseUp(object sender, MouseButtonEventArgs e)
        {
            TextBox txt = FindResource("flyoutContent") as TextBox;
            var parent = txt.Parent;
            //断开父级连接
            if (parent is Grid p)
            {
                p.Children.Clear();
            }
            IMapLayerInfo layer = (sender as FrameworkElement)?.DataContext as IMapLayerInfo;
            txt.DataContext = layer;
            //Flyout没有焦点，所以增加一个Grid来获取失去焦点的事件
            Grid g = new Grid();
            g.Children.Add(txt);
            Flyout f = new Flyout()
            {
                Placement = iNKORE.UI.WPF.Modern.Controls.Primitives.FlyoutPlacementMode.Bottom,
                Content = g,
            };

            // 之前只有失焦才写回，而 Flyout 会先关掉、TextBox 已被摘下来，改完名字经常不生效；
            // 这里回车立即提交，失焦也提交一次（Cancel 时还原）。
            string originalGroup = layer?.Group;
            KeyEventHandler keyDownHandler = null;
            void Commit() => txt.GetBindingExpression(TextBox.TextProperty)?.UpdateSource();
            void Unsubscribe()
            {
                if (keyDownHandler != null)
                {
                    txt.KeyDown -= keyDownHandler;
                    keyDownHandler = null;
                }
                g.LostFocus -= OnLostFocus;
            }
            void OnLostFocus(object p1, RoutedEventArgs p2)
            {
                Commit();
                EndEdit();
            }
            void EndEdit()
            {
                Unsubscribe();
                f.Hide();
                // 分组是按 Group 属性分出来的：只有真的改了名字、且当前正按组别查看时才需要重排，
                // 否则点开看一眼就把整个列表重建一遍，还会把多选和滚动位置清掉
                if (ViewModel?.ViewType == 1 && layer != null && layer.Group != originalGroup)
                {
                    RefreshGrouping();
                }
            }
            keyDownHandler = (p1, p2) =>
            {
                if (p2.Key == Key.Enter)
                {
                    Commit();
                    p2.Handled = true;
                    EndEdit();
                }
                else if (p2.Key == Key.Escape)
                {
                    txt.GetBindingExpression(TextBox.TextProperty)?.UpdateTarget();
                    p2.Handled = true;
                    EndEdit();
                }
            };
            txt.KeyDown += keyDownHandler;
            g.LostFocus += OnLostFocus;
            // Flyout 也可能不经失焦就被关掉（窗口失活、宿主卸载），这里兜底退订，避免处理器越挂越多
            f.Closed += (p1, p2) => Unsubscribe();

            f.ShowAt(sender as FrameworkElement);

            txt.Focus();
            txt.SelectAll();
        }

        /// <summary>
        /// 删除一条加载失败的图层占位。
        /// </summary>
        private async void UnloadedLayerDelete_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as FrameworkElement)?.DataContext is not UnloadedLayerEntry entry || ViewModel == null)
            {
                return;
            }
            try
            {
                ViewModel.RemoveUnloaded(entry);
                try
                {
                    // 从配置里删掉还不够，要落盘，下次启动才不会又写回这条图层（D17）
                    Layers.Save();
                }
                catch
                {
                    // 落盘失败就把占位放回去：界面与磁盘必须一致，下面的“未做任何更改”才成立（D63）
                    Layers.RestoreUnloaded(entry);
                    throw;
                }
                App.Log.Info($"已删除加载失败的图层配置：{entry.Name ?? entry.Layer?.SourceName}");
            }
            catch (Exception ex)
            {
                App.Log.Error("删除加载失败的图层配置失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "删除图层失败，未做任何更改");
            }
        }

        /// <summary>
        /// 根据视图高度，更新视图布局。
        /// </summary>
        private void UpdateLayout(double height)
        {
            var r = FindResource("bdGroups") as Border;
            if (height < 800)
            {
                lvwViewTypes.HorizontalAlignment = HorizontalAlignment.Left;
                btnGroups.Visibility = Visibility.Visible;
                groupContent.Visibility = Visibility.Collapsed;
                groupContent.Content = null;
                flyoutGroups.Content = r;
                r.Background = Brushes.Transparent;
            }
            else
            {
                lvwViewTypes.HorizontalAlignment = HorizontalAlignment.Center;
                btnGroups.Visibility = Visibility.Collapsed;
                groupContent.Visibility = Visibility.Visible;
                flyoutGroups.Content = null;
                groupContent.Content = r;
                r.SetResourceReference(BackgroundProperty, "SystemControlBackgroundChromeMediumBrush");
            }
        }

        /// <summary>
        /// 更新分组视图。
        /// </summary>
        private void UpdateView()
        {
            if (ViewModel == null)
            {
                return;
            }
            CollectionView view = (CollectionView)CollectionViewSource.GetDefaultView(ViewModel.Items)
                ?? throw new Exception();
            dataGrid.GroupStyle.Clear();
            view.GroupDescriptions.Clear();
            switch (ViewModel.ViewType)
            {
                case 0://顺序
                    view.Filter = null;
                    break;

                case 1://组别
                    // 占位项没有 Group，留在分组里会被归进一个空组；分组视图下把它们从集合里过滤掉
                    view.Filter = IsRealLayer;
                    dataGrid.GroupStyle.Add(new GroupStyle() { ContainerStyle = FindResource("groupStyle") as Style });
                    view.GroupDescriptions.Add(new PropertyGroupDescription(nameof(ILayerInfo.Group)));
                    break;

                case 2://类型
                    view.Filter = IsRealLayer;
                    dataGrid.GroupStyle.Add(new GroupStyle() { ContainerStyle = FindResource("groupStyle") as Style });
                    view.GroupDescriptions.Add(new PropertyGroupDescription(nameof(MapLayerInfo.GeometryType)));
                    break;

                default:
                    view.Filter = null;
                    break;
            }
        }

        private static bool IsRealLayer(object item) => item is IMapLayerInfo;

        /// <summary>
        /// 刷新分组：改过 Group 之后集合视图不会自己重排。
        /// </summary>
        private void RefreshGrouping()
        {
            if (ViewModel == null)
            {
                return;
            }
            if (CollectionViewSource.GetDefaultView(ViewModel.Items) is CollectionView view)
            {
                view.Refresh();
            }
            SyncSelectionFromViewModel();
        }

        private void ViewModel_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            switch (e.PropertyName)
            {
                case nameof(LayerListPanelViewModel.ViewType):
                    UpdateView();
                    SyncSelectionFromViewModel();
                    break;
                case nameof(LayerListPanelViewModel.UseCompactLayerList):
                    SetListDataTemplate();
                    break;
                case nameof(LayerListPanelViewModel.SelectedItem):
                    SyncSelectionFromViewModel();
                    break;
                default:
                    break;
            }
        }

        private void HostWindow_SizeChanged(object sender, SizeChangedEventArgs e)
        {
            UpdateLayout(e.NewSize.Height);
        }
    }

    /// <summary>
    /// 真实图层与 D63 占位项的模板选择：占位项没有 IsLoaded/Group/GeometryType，
    /// 不能和真实图层共用模板（否则每条绑定都会在错误的类型上报“找不到属性”）。
    /// </summary>
    public sealed class LayerItemTemplateSelector : DataTemplateSelector
    {
        public bool IsCompact { get; set; }

        public DataTemplate NormalTemplate { get; set; }

        public DataTemplate CompactTemplate { get; set; }

        public DataTemplate UnloadedNormalTemplate { get; set; }

        public DataTemplate UnloadedCompactTemplate { get; set; }

        public override DataTemplate SelectTemplate(object item, DependencyObject container)
        {
            if (item is UnloadedLayerEntry)
            {
                return IsCompact ? UnloadedCompactTemplate : UnloadedNormalTemplate;
            }
            if (item is IMapLayerInfo)
            {
                return IsCompact ? CompactTemplate : NormalTemplate;
            }
            return base.SelectTemplate(item, container);
        }
    }
}
