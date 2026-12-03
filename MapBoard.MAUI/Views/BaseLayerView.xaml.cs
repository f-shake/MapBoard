using MapBoard.Mapping;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Views.Hosting;
using Microsoft.Maui.Controls;
using System;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Views;

public partial class BaseLayerView : ContentView, ISidePanel
{
    public SwipeDirection Direction => SwipeDirection.Left;

    public int Length => 300;

    public bool Standalone => false;

    /// <summary>
    /// 地图控件。XAML 里声明的子视图不能构造注入，由 <see cref="MainPage"/> 创建后赋值。
    /// </summary>
    public MainMapView MapView { get; set; }

    private BaseLayerViewModel ViewModel => BindingContext as BaseLayerViewModel;

    public BaseLayerView()
    {
        InitializeComponent();
    }

    public void OnPanelClosed()
    {
        ViewModel?.Save();
    }

    public void OnPanelOpening()
    {
        // 启动期地图加载可能把默认底图追加进设置，而 ViewModel 是启动期构造的，打开面板时重新读一次
        ViewModel?.ReloadFromSettings();
    }

    private async void AddNewBaseLayerButton_Clicked(object sender, EventArgs e)
    {
        await ShowBaseLayerDialogAsync(false);
    }

    /// <summary>
    /// 新增或修改底图。原生对话框承载“名称 + 地址”两行内容，校验失败时保持对话框打开。
    /// </summary>
    private async Task ShowBaseLayerDialogAsync(bool modify, BaseLayerInfo modifyingBaseLayer = null)
    {
        BaseLayerViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        var nameEntry = new Entry
        {
            Text = modify ? modifyingBaseLayer.Name : string.Empty,
        };
        var addressEditor = new Editor
        {
            HeightRequest = 100,
            Text = modify ? modifyingBaseLayer.Path : string.Empty,
        };
        var errorLabel = new Label
        {
            IsVisible = false,
            Margin = new Thickness(0, 4, 0, 0),
        };
        errorLabel.SetAppThemeColor(Label.TextColorProperty, Color.FromArgb("#B3261E"), Color.FromArgb("#F2B8B5"));

        var content = new VerticalStackLayout
        {
            Padding = new Thickness(24, 8, 24, 0),
            Spacing = 4,
        };
        content.Add(new Label { Text = "名称" });
        content.Add(nameEntry);
        content.Add(new Label
        {
            Text = "地址",
            Margin = new Thickness(0, 8, 0, 0),
        });
        content.Add(addressEditor);
        content.Add(errorLabel);

        var options = new DialogOptions
        {
            Title = modify ? "修改底图" : "新增底图",
            Cancelable = true,
            PrimaryText = "确定",
            SecondaryText = "取消",
        };

        await NativeDialogHost.ShowAsync(content, options, async () =>
        {
            string name = nameEntry.Text;
            string url = addressEditor.Text;
            string error = viewModel.ValidateBaseLayer(name, url, modify ? modifyingBaseLayer : null);
            if (error != null)
            {
                errorLabel.Text = error;
                errorLabel.IsVisible = true;
                return false;
            }

            if (modify)
            {
                await ModifyLayerAsync(viewModel, modifyingBaseLayer, name, url);
            }
            else
            {
                await AddLayerAsync(viewModel, name, url);
            }

            return true;
        });
    }

    private async Task AddLayerAsync(BaseLayerViewModel viewModel, string name, string url)
    {
        MainMapView mapView = RequireMapView();
        await viewModel.AddBaseLayerAsync(name, url, async baseLayer =>
        {
            await MapViewHelper.AddLayerAsync(mapView.Map.Basemap, baseLayer, true);
        });
    }

    private async Task ModifyLayerAsync(BaseLayerViewModel viewModel, BaseLayerInfo baseLayer, string name, string url)
    {
        if (baseLayer == null)
        {
            return;
        }

        MainMapView mapView = RequireMapView();
        // 视图先记住旧名字：ViewModel 会把 baseLayer.Name 改成新名字，之后要按旧名字找地图里的底图
        string oldName = baseLayer.Name;
        await viewModel.ModifyBaseLayerAsync(baseLayer, name, url,
            layer => ApplyModifiedLayerToMapAsync(mapView, oldName, layer));
    }

    private static async Task ApplyModifiedLayerToMapAsync(MainMapView mapView, string oldName, BaseLayerInfo baseLayer)
    {
        var esriBaseLayers = mapView.Map.Basemap.BaseLayers;
        var oldLayer = esriBaseLayers.FirstOrDefault(p => p.Name == oldName);
        int index = oldLayer == null ? -1 : esriBaseLayers.IndexOf(oldLayer);
        if (oldLayer != null)
        {
            esriBaseLayers.Remove(oldLayer);
        }

        await MapViewHelper.AddLayerAsync(mapView.Map.Basemap, baseLayer, true, index);
    }

    private void LayerVisibleSwitch_Toggled(object sender, ToggledEventArgs e)
    {
        if (sender is not Switch switchControl || switchControl.BindingContext is not BaseLayerInfo baseLayer)
        {
            return;
        }

        MainMapView mapView = MapView;
        if (mapView?.Map?.Basemap == null)
        {
            return;
        }

        var esriBaseLayer = mapView.Map.Basemap.BaseLayers.FirstOrDefault(p => p.Name == baseLayer.Name);
        if (esriBaseLayer != null)
        {
            esriBaseLayer.IsVisible = baseLayer.Visible;
        }
    }

    private async void BaseLayerCollection_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (sender is not CollectionView collectionView || e.CurrentSelection.Count == 0)
        {
            return;
        }

        BaseLayerInfo baseLayer = e.CurrentSelection[0] as BaseLayerInfo;
        collectionView.SelectedItem = null;
        if (baseLayer == null)
        {
            return;
        }

        BaseLayerViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        await viewModel.HandleLayerActionAsync(
            baseLayer,
            () => ShowBaseLayerDialogAsync(true, baseLayer),
            RemoveLayerFromMap);
    }

    private void RemoveLayerFromMap(BaseLayerInfo baseLayer)
    {
        var esriBaseLayers = MapView?.Map?.Basemap?.BaseLayers;
        if (esriBaseLayers == null)
        {
            return;
        }

        var esriBaseLayer = esriBaseLayers.FirstOrDefault(p => p.Name == baseLayer.Name);
        if (esriBaseLayer != null)
        {
            esriBaseLayers.Remove(esriBaseLayer);
        }
    }

    private async void ClearCache_Tapped(object sender, TappedEventArgs e)
    {
        BaseLayerViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        await viewModel.ClearCacheAsync(() => TileCacheDbContext.ClearCacheAsync());
    }

    /// <summary>
    /// 地图控件由父视图注入；没注入说明接线漏了，直接抛出而不是静默什么都不发生。
    /// </summary>
    private MainMapView RequireMapView()
    {
        return MapView ?? throw new InvalidOperationException("底图面板尚未注入地图视图");
    }
}
