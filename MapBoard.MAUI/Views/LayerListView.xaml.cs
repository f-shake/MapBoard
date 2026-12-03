using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services.Menus;
using MapBoard.Views.Dialogs;
using System.Collections.Specialized;
using System.Linq;

namespace MapBoard.Views;

public partial class LayerListView : ContentView, ISidePanel
{
    private bool isLoaded;

    public LayerListView()
    {
        InitializeComponent();
    }

    public SwipeDirection Direction => SwipeDirection.Left;

    public int Length => 300;

    public bool Standalone => false;

    /// <summary>
    /// 地图控件。XAML 里声明的子视图不能构造注入，由 <see cref="MainPage"/> 创建后赋值。
    /// </summary>
    public MainMapView MapView { get; set; }

    /// <summary>
    /// 原生菜单服务。菜单要平台控件做锚点，共享层没有这个契约，所以由父视图注入。
    /// </summary>
    public IMenuService MenuService { get; set; }

    private LayerViewModel ViewModel => BindingContext as LayerViewModel;

    protected override void OnBindingContextChanged()
    {
        base.OnBindingContextChanged();

        // 面板可能在图层加载完成前就显示：先按配置决定显示哪一份列表，避免两份列表同时可见（D7）
        if (BindingContext is LayerViewModel viewModel)
        {
            rbtnByGroup.IsChecked = viewModel.GroupLayers;
            rbtnByLevel.IsChecked = !viewModel.GroupLayers;
        }
    }

    public void OnPanelClosed()
    {
    }

    public void OnPanelOpening()
    {
        // 面板打开时再兜一次：地图可能比视图的 Loaded 更晚就绪
        TryAttachLayers();
    }

    private void ContentView_Loaded(object sender, EventArgs e)
    {
        if (isLoaded)
        {
            return;
        }

        isLoaded = true;
        if (MapView == null)
        {
            return;
        }

        MapView.MapLoaded += MapView_MapLoaded;
        MapView.Layers.CollectionChanged += Layers_CollectionChanged;
        TryAttachLayers();
    }

    /// <summary>
    /// 把视图的图层集合接到 ViewModel 上。地图可能晚于视图创建，所以多个时机都会调。
    /// </summary>
    private void TryAttachLayers()
    {
        LayerViewModel viewModel = ViewModel;
        if (viewModel == null || MapView?.Layers == null)
        {
            return;
        }

        if (viewModel.Layers != MapView.Layers)
        {
            viewModel.Layers = MapView.Layers;
        }
    }

    private void MapView_MapLoaded(object sender, EventArgs e)
    {
        TryAttachLayers();
    }

    private void Layers_CollectionChanged(object sender, NotifyCollectionChangedEventArgs e)
    {
        LayerViewModel viewModel = ViewModel;
        if (viewModel?.Layers == null || viewModel.Layers.IsBatchLoading)
        {
            return;
        }

        viewModel.Update();
    }

    private async void LayerRow_Tapped(object sender, TappedEventArgs e)
    {
        if ((sender as BindableObject)?.BindingContext is not IMapLayerInfo layer)
        {
            return;
        }

        LayerViewModel viewModel = ViewModel;
        if (viewModel == null || MenuService == null)
        {
            return;
        }

        PopupMenuItem[] items = viewModel.LayerMenuItems
            .Select(p => new PopupMenuItem(p))
            .ToArray();
        // 锚点用列表控件本身：菜单贴着整个列表弹出，与原先 ListView 行菜单的行为一致
        var anchor = lvwGroups.IsVisible ? lvwGroups : lvwLayers;
        int result = await MenuService.ShowMenuAsync(anchor, items, viewModel.LayerMenuTitle);
        switch (result)
        {
            case 0:
                viewModel.CloseAllPanels();
                await LayerQueryView.ShowAsync(layer);
                break;
            case 1:
                viewModel.CloseAllPanels();
                await AttributeTableView.ShowAsync(layer);
                break;
            case 2:
                viewModel.CloseAllPanels();
                await LayerStyleView.ShowAsync(layer);
                break;
            case 3:
                await viewModel.RemoveLayerAsync(layer);
                break;
            default:
                break;
        }
    }

    private void GroupHeader_Tapped(object sender, TappedEventArgs e)
    {
        if ((sender as BindableObject)?.BindingContext is not LayerGroupList group)
        {
            return;
        }
        // 三态的处理：全可见时点击隐藏整组；全隐藏或部分可见时点击显示整组
        group.SetAllVisible(group.Visible != true);
    }

    private void UpdateListType(bool group)
    {
        // 两份列表各自固定 IsGrouped 与 ItemsSource，这里只切换可见性：
        // 运行时同时改 IsGrouped/ItemsSource 会让 MAUI 重建分组适配器，容易丢组头或抛异常（dotnet/maui#17864）
        lvwGroups.IsVisible = group;
        lvwLayers.IsVisible = !group;
        if (ViewModel != null)
        {
            ViewModel.GroupLayers = group;
        }
    }

    private void ViewTypeRadioButton_CheckChanged(object sender, CheckedChangedEventArgs e)
    {
        if (e.Value)
        {
            UpdateListType(sender == rbtnByGroup);
        }
    }
}
