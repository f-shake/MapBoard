using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO.Formats.Gps;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services.Menus;
using MapBoard.Util;
using System.Diagnostics;
using System.Linq;

namespace MapBoard.Views;

/// <summary>
/// 轨迹面板。
/// </summary>
/// <remarks>
/// B11 起业务状态与命令都在 <see cref="TrackViewModel"/>；这里只留控件事件转发、原生菜单宿主、
/// 地图控件上的动作（叠加 GPX、转换为图层、清除叠加）以及面板生命周期。
/// 地图控件由父视图注入到 <see cref="MapView"/>，不再通过静态实例入口取。
/// </remarks>
public partial class TrackView : ContentView, ISidePanel, ITrackMapHost
{
    private TrackViewModel attachedViewModel;

    public TrackView()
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

    private TrackViewModel ViewModel => BindingContext as TrackViewModel;

    public async void OnPanelOpened()
    {
        TrackViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        try
        {
            await viewModel.OnPanelOpenedAsync();
        }
        catch (Exception ex)
        {
            //面板打开属于事件边界：失败不能把进程带崩，界面照常可用
            Debug.WriteLine($"打开轨迹面板时刷新列表失败：{ex}");
        }
    }

    protected override void OnBindingContextChanged()
    {
        base.OnBindingContextChanged();

        if (attachedViewModel != null)
        {
            attachedViewModel.MapHost = null;
        }

        attachedViewModel = BindingContext as TrackViewModel;
        if (attachedViewModel != null)
        {
            attachedViewModel.MapHost = this;
        }
    }

    private void ContentPage_Loaded(object sender, EventArgs e)
    {
        ViewModel?.RefreshRunningState();
    }

    private async void LoadOtherGpx_Tapped(object sender, TappedEventArgs e)
    {
        try
        {
            PickOptions options = new PickOptions()
            {
                PickerTitle = "选取GPX轨迹文件",
                FileTypes = new FilePickerFileType(new Dictionary<DevicePlatform, IEnumerable<string>>()
                {
                    [DevicePlatform.Android] = ["application/gpx", "application/gpx+xml", "application/octet-stream"],
                    [DevicePlatform.WinUI] = ["*.gpx"]
                })
            };
            var file = (await FilePicker.Default.PickAsync(options))?.FullPath;
            if (file != null && attachedViewModel != null)
            {
                await attachedViewModel.OpenGpxFileCommand.ExecuteAsync(file);
            }
        }
        catch (Exception ex)
        {
            //文件选择属于平台调用；失败时无法走 VM 的提示通道，记日志即可
            Debug.WriteLine($"选择GPX轨迹文件失败：{ex}");
        }
    }

    private async void GpxRow_Tapped(object sender, TappedEventArgs e)
    {
        TrackViewModel viewModel = ViewModel;
        GpxFileItem file = e.Parameter as GpxFileItem
            ?? (sender as BindableObject)?.BindingContext as GpxFileItem;
        if (viewModel == null || file == null)
        {
            return;
        }

        try
        {
            if (MenuService == null)
            {
                return;
            }

            PopupMenuItem[] items = ["加载", "分享", "删除", "删除本条及更早的轨迹"];
            var result = await MenuService.ShowMenuAsync(clvGpxList, items, "轨迹");
            if (result < 0)
            {
                return;
            }

            switch (result)
            {
                case 0:
                    await viewModel.LoadGpxFileCommand.ExecuteAsync(file);
                    break;
                case 1:
                    //分享是平台能力，ViewModel 只负责列表与文件状态
                    await Share.Default.RequestAsync(new ShareFileRequest("分享轨迹", new ShareFile(file.FilePath)));
                    break;
                case 2:
                    await viewModel.DeleteGpxFileCommand.ExecuteAsync(file);
                    break;
                case 3:
                    await viewModel.DeleteGpxFilesBeforeCommand.ExecuteAsync(file);
                    break;
            }
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"处理轨迹列表项操作失败：{ex}");
        }
    }

    Task ITrackMapHost.LoadOverlayAsync(GpxDocument gpx)
    {
        MainMapView mapView = RequireMapView();
        TrackOverlayHelper overlay = mapView.TrackOverlay
            ?? throw new InvalidOperationException("地图尚未加载完成");
        return LoadOverlayCoreAsync(mapView, overlay, gpx);
    }

    Task ITrackMapHost.ConvertToLayerAsync(string gpxPath)
    {
        return ConvertToLayerCoreAsync(RequireMapView(), gpxPath);
    }

    void ITrackMapHost.ClearOverlay()
    {
        //地图还没加载完时轨迹叠加层尚未创建，这里判空，避免点“移除轨迹”时直接空引用
        MapView?.TrackOverlay?.Clear();
    }

    private async Task LoadOverlayCoreAsync(MainMapView mapView, TrackOverlayHelper overlay, GpxDocument gpx)
    {
        Envelope extent = await overlay.LoadColoredGpxAsync(gpx);
        await mapView.ZoomToGeometryAsync(extent);
    }

    private async Task ConvertToLayerCoreAsync(MainMapView mapView, string gpxPath)
    {
        var layer = await LayerUtility.CreateLayerAsync(
            GeometryType.Polyline,
            mapView.Layers,
            Path.GetFileNameWithoutExtension(gpxPath));
        layer.Renderer.DefaultSymbol = new SymbolInfo()
        {
            OutlineWidth = 6,
            LineColor = System.Drawing.Color.FromArgb(0x54, 0xA5, 0xF6)
        };
        layer.ApplyStyle();

        GpxDocument gpx = await GpxSerializer.FromFileAsync(gpxPath);
        var points = gpx.GetPoints();
        var line = new Polyline(points.Select(p => p.ToXYMapPoint()));
        var feature = layer.CreateFeature(null, line);
        await layer.AddFeatureAsync(feature, FeaturesChangedSource.Initialize);
        var extent = await layer.QueryExtentAsync(new QueryParameters());
        await mapView.ZoomToGeometryAsync(extent);
    }

    private MainMapView RequireMapView()
    {
        return MapView ?? throw new InvalidOperationException("地图尚未加载完成");
    }
}
