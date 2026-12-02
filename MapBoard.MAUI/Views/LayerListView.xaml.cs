using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Services.Menus;
using MapBoard.ViewModels;
using MapBoard.Views.Dialogs;
using System.Collections.Specialized;

namespace MapBoard.Views;

public partial class LayerListView : ContentView, ISidePanel
{
    private readonly LayerViewViewModel viewModel = new LayerViewViewModel();
    private bool isLoaded = false;

    public LayerListView()
    {
        InitializeComponent();
        BindingContext = viewModel;
        // 面板可能在图层加载完成前就显示：先按配置决定显示哪一份列表，避免两份列表同时可见（D7）
        if (MobileConfig.Instance.GroupLayers)
        {
            rbtnByGroup.IsChecked = true;
        }
        else
        {
            rbtnByLevel.IsChecked = true;
        }
    }

    public SwipeDirection Direction => SwipeDirection.Left;

    public int Length => 300;

    public bool Standalone => false;

    public void OnPanelClosed()
    {
    }

    public void OnPanelOpening()
    {
    }

    private void ContentView_Loaded(object sender, EventArgs e)
    {
        if (isLoaded)
        {
            return;
        }
        isLoaded = true;
        MainMapView.Current.MapLoaded += MapView_MapLoaded;
        MainMapView.Current.Layers.CollectionChanged += Layers_CollectionChanged;
        MapView_MapLoaded(sender, e);
    }

    private void Layers_CollectionChanged(object sender, NotifyCollectionChangedEventArgs e)
    {
        if (!MainMapView.Current.Layers.IsBatchLoading)
        {
            viewModel.Update();
        }
    }

    private void MapView_MapLoaded(object sender, EventArgs e)
    {
        viewModel.Layers = MainMapView.Current.Layers;
        viewModel.Update();
    }

    private async void LayerRow_Tapped(object sender, TappedEventArgs e)
    {
        if ((sender as BindableObject)?.BindingContext is not IMapLayerInfo layer)
        {
            return;
        }

        PopupMenuItem[] items =
        [
            new PopupMenuItem("查询要素"),
            new PopupMenuItem("属性表"),
            new PopupMenuItem("配置样式"),
            new PopupMenuItem("删除"),
        ];
        // 锚点用列表控件本身：菜单贴着整个列表弹出，与原先 ListView 行菜单的行为一致
        var anchor = lvwGroups.IsVisible ? lvwGroups : lvwLayers;
        var result = await MenuService.Instance.ShowMenuAsync(anchor, items, "图层选项");
        switch (result)
        {
            case 0:
                MainPage.Current.CloseAllPanel();
                await LayerQueryView.ShowAsync(layer);
                break;
            case 1:
                MainPage.Current.CloseAllPanel();
                await AttributeTableView.ShowAsync(layer);
                break;
            case 2:
                MainPage.Current.CloseAllPanel();
                await LayerStyleView.ShowAsync(layer);
                break;
            case 3:
                if (await MainPage.Current.DisplayAlert("移除图层", "是否移除选择的图层？", "确定", "取消"))
                {
                    await MainMapView.Current.Layers.RemoveAsync(layer);
                    MainMapView.Current.Layers.Save();
                }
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
        MobileConfig.Instance.GroupLayers = group;
    }

    private void ViewTypeRadioButton_CheckChanged(object sender, CheckedChangedEventArgs e)
    {
        if (e.Value)
        {
            UpdateListType(sender == rbtnByGroup);
        }
    }
}
