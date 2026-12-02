using Esri.ArcGISRuntime.Mapping;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.ViewModels;
using MapBoard.Views.Hosting;
using Microsoft.Extensions.Logging;
using System.Diagnostics;
using Application = Microsoft.Maui.Controls.Application;
using Switch = Microsoft.Maui.Controls.Switch;
using MapBoard.Util;
using System.Reflection.Metadata;
using Microsoft.EntityFrameworkCore;

namespace MapBoard.Views;

public partial class BaseLayerView : ContentView, ISidePanel
{
    public SwipeDirection Direction => SwipeDirection.Left;

    public int Length => 300;

    public bool Standalone => false;

    public BaseLayerView()
    {
        InitializeComponent();
    }

    public void OnPanelClosed()
    {
        (BindingContext as BaseLayerViewViewModel).Save();
    }

    public void OnPanelOpening()
    {
        BindingContext ??= new BaseLayerViewViewModel();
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
            var name = nameEntry.Text;
            var url = addressEditor.Text;
            if (string.IsNullOrEmpty(name) || string.IsNullOrEmpty(url))
            {
                errorLabel.Text = "名称和地址都必须填写";
                errorLabel.IsVisible = true;
                return false;
            }

            var viewModel = BindingContext as BaseLayerViewViewModel;
            if (viewModel.BaseLayers.Any(p => p.Name == name)
                && (!modify || modifyingBaseLayer.Name != name))
            {
                errorLabel.Text = "该名称的底图已存在";
                errorLabel.IsVisible = true;
                return false;
            }

            if (modify)
            {
                await ModifyLayerAsync(modifyingBaseLayer, name, url);
            }
            else
            {
                await AddLayerAsync(name, url);
            }

            return true;
        });
    }

    private async Task AddLayerAsync(string name, string url)
    {
        var handle = ProgressPopup.Show("正在添加底图");
        try
        {
            var baseLayer = new BaseLayerInfo()
            {
                Name = name,
                Path = url,
                Type = BaseLayerType.WebTiledLayer
            };
            (BindingContext as BaseLayerViewViewModel).BaseLayers.Insert(0, baseLayer);
            await MapViewHelper.AddLayerAsync(MainMapView.Current.Map.Basemap, baseLayer, true);
        }
        catch (Exception ex)
        {
            await MainPage.Current.DisplayAlert("添加失败", ex.Message, "确定");
        }
        finally
        {
            handle.Close();
        }
    }

    private async Task ModifyLayerAsync(BaseLayerInfo baseLayer, string name, string url)
    {
        var handle = ProgressPopup.Show("正在修改底图");
        try
        {
            (BindingContext as BaseLayerViewViewModel).Save();
            var esriBaseLayers = MainMapView.Current.Map.Basemap.BaseLayers;
            var esriBaseLayer = esriBaseLayers.First(p => p.Name == baseLayer.Name);
            int index = esriBaseLayers.IndexOf(esriBaseLayer);
            esriBaseLayers.RemoveAt(index);
            baseLayer.Name = name;
            baseLayer.Path = url;
            await MapViewHelper.AddLayerAsync(MainMapView.Current.Map.Basemap, baseLayer, true, index);
        }
        catch (Exception ex)
        {
            await MainPage.Current.DisplayAlert("添加失败", ex.Message, "确定");
        }
        finally
        {
            handle.Close();
        }
    }

    private void LayerVisibleSwitch_Toggled(object sender, ToggledEventArgs e)
    {
        var view = sender as Switch;
        if (view.BindingContext is BaseLayerInfo baseLayer)
        {
            var esriBaseLayer = MainMapView.Current.Map.Basemap.BaseLayers.FirstOrDefault(p => p.Name == baseLayer.Name);
            if (esriBaseLayer != null)
            {
                esriBaseLayer.IsVisible = baseLayer.Visible;
            }
        }
    }

    private async void BaseLayerCollection_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        var collectionView = sender as CollectionView;
        if (collectionView == null || e.CurrentSelection.Count == 0)
        {
            return;
        }

        var baseLayer = e.CurrentSelection[0] as BaseLayerInfo;
        collectionView.SelectedItem = null;
        if (baseLayer == null)
        {
            return;
        }

        string deleteText = "删除";
        string modifyText = "修改";
        var result = await MainPage.Current.DisplayActionSheet("底图操作", "取消", null, deleteText, modifyText);
        if (result == deleteText)
        {
            (BindingContext as BaseLayerViewViewModel).BaseLayers.Remove(baseLayer);
            var esriBaseLayer = MainMapView.Current.Map.Basemap.BaseLayers.First(p => p.Name == baseLayer.Name);
            MainMapView.Current.Map.Basemap.BaseLayers.Remove(esriBaseLayer);
        }
        else if (result == modifyText)
        {
            await ShowBaseLayerDialogAsync(true, baseLayer);
        }
    }

    private async void ClearCache_Tapped(object sender, TappedEventArgs e)
    {
        if (await MainPage.Current.DisplayAlert("清除缓存", "是否清除所有底图缓存？", "是", "否"))
        {
            await TileCacheDbContext.ClearCacheAsync();
            await MainPage.Current.DisplayAlert("清除缓存", "缓存已清空", "关闭");
        }
    }
}