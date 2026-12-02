#if ANDROID
using Android.Content;
using Android.App;
using MapBoard.Platforms.Android;
using Application = Android.App.Application;
#endif
using CommunityToolkit.Maui.Alerts;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO;
using MapBoard.IO.Formats.Gps;
using MapBoard.Mapping;
using MapBoard.Models;
using MapBoard.Services;
using MapBoard.Services.Menus;
using MapBoard.Util;
using MapBoard.ViewModels;
using System.Diagnostics;
using System.Linq;

namespace MapBoard.Views;

public partial class TrackView : ContentView, ISidePanel
{
    private static readonly string DeletedGpxDir = Path.Combine(FolderPaths.TrackPath, "deleted");

    public TrackView()
    {
        InitializeComponent();
        BindingContext = new TrackViewViewModel();

        //轨迹记录有异常，在此处处理
        TrackService.ExceptionThrown += TrackService_ExceptionThrown;

        //处理TrackService.Current发生改变，即轨迹记录的开始和停止事件
        TrackService.CurrentChanged += TrackService_StaticPropertyChanged;

        //轨迹记录结束、GPX保存后，更新GPX文件列表
        TrackService.GpxSaved += TrackService_GpxSaved;
    }

    public SwipeDirection Direction => SwipeDirection.Left;

    public int Length => 300;

    public bool Standalone => false;

    private TrackViewViewModel ViewModel => (TrackViewViewModel)BindingContext;

    public async void OnPanelOpened()
    {
        //每次打开都强制按当前记录状态重算一次，避免卡在“记录中”把列表整块藏起来
        UpdateRunningState();
        await RefreshGpxFilesAsync(false);
    }

    private void ContentPage_Loaded(object sender, EventArgs e)
    {
        UpdateRunningState();
    }

    private async void RefreshGpxFiles_Tapped(object sender, TappedEventArgs e)
    {
        await RefreshGpxFilesAsync(true);
    }

    private async Task RefreshGpxFilesAsync(bool showFailureToast)
    {
        await ViewModel.LoadGpxFilesAsync();
        UpdateRunningState();
        if (showFailureToast && !string.IsNullOrEmpty(ViewModel.Status))
        {
            await Toast.Make(ViewModel.Status).Show();
        }
    }

    private async void GpxRow_Tapped(object sender, TappedEventArgs e)
    {
        var file = e.Parameter as GpxAndFileInfo
            ?? (sender as BindableObject)?.BindingContext as GpxAndFileInfo;
        if (file == null)
        {
            return;
        }

        PopupMenuItem[] items = ["加载", "分享", "删除", "删除本条及更早的轨迹"];
        var result = await MenuService.Instance.ShowMenuAsync(clvGpxList, items, "轨迹");
        if (result < 0)
        {
            return;
        }

        switch (result)
        {
            case 0:
                await LoadGpxAsync(file.File.FullName);
                break;
            case 1:
                await Share.Default.RequestAsync(new ShareFileRequest("分享轨迹", new ShareFile(file.File.FullName)));
                break;
            case 2:
                if (await MainPage.Current.DisplayAlert("删除轨迹", $"是否要删除{file.File.Name}？", "是", "否"))
                {
                    await DeleteGpxFilesAsync([file]);
                }
                break;
            case 3:
                var gpxs = ViewModel.GpxFiles.Where(p => p.File.Time <= file.File.Time).ToList();
                if (await MainPage.Current.DisplayAlert("删除轨迹", $"是否要删除{gpxs.Count}个轨迹？", "是", "否"))
                {
                    await DeleteGpxFilesAsync(gpxs);
                }
                break;
        }
    }

    private async Task DeleteGpxFilesAsync(IReadOnlyList<GpxAndFileInfo> files)
    {
        var missingCount = 0;
        var failedCount = 0;
        try
        {
            if (!Directory.Exists(DeletedGpxDir))
            {
                Directory.CreateDirectory(DeletedGpxDir);
            }

            foreach (var gpx in files)
            {
                var source = gpx.File.FullName;
                if (!File.Exists(source))
                {
                    missingCount++;
                    continue;
                }

                try
                {
                    var target = Path.Combine(DeletedGpxDir, Path.GetFileName(source));
                    File.Move(source, target, true);
                }
                catch (Exception ex)
                {
                    failedCount++;
                    Debug.WriteLine($"删除轨迹文件失败：{source}；{ex}");
                }
            }
        }
        catch (Exception ex)
        {
            failedCount++;
            Debug.WriteLine($"准备轨迹删除目录失败：{DeletedGpxDir}；{ex}");
        }
        finally
        {
            //无论成功与否都刷新列表，避免把已经移走的条目留在界面上
            await RefreshGpxFilesAsync(false);
        }

        if (missingCount > 0 && failedCount == 0)
        {
            await Toast.Make("文件已不存在，列表已刷新").Show();
        }
        else if (failedCount > 0)
        {
            await Toast.Make($"{failedCount} 个轨迹文件删除失败，列表已刷新").Show();
        }
    }

    private async Task ConvertToLayerAsync(string path)
    {
        var handle = ProgressPopup.Show("正在转为图层");
        try
        {
            MainPage.Current.ClosePanel<TrackView>();

            var layer = await LayerUtility.CreateLayerAsync(GeometryType.Polyline, MainMapView.Current.Layers, Path.GetFileNameWithoutExtension(path));
            layer.Renderer.DefaultSymbol = new Model.SymbolInfo()
            {
                OutlineWidth = 6,
                LineColor = System.Drawing.Color.FromArgb(0x54, 0xA5, 0xF6)
            };
            layer.ApplyStyle();

            GpxDocument gpx = await GpxSerializer.FromFileAsync(path);
            var points = gpx.GetPoints();
            var line = new Polyline(points.Select(p => p.ToXYMapPoint()));
            var feature = layer.CreateFeature(null, line);
            await layer.AddFeatureAsync(feature, Mapping.Model.FeaturesChangedSource.Initialize);
            var extent = await layer.QueryExtentAsync(new Esri.ArcGISRuntime.Data.QueryParameters());
            await MainMapView.Current.ZoomToGeometryAsync(extent);
        }
        catch (Exception ex)
        {
            await MainPage.Current.DisplayAlert("转换失败", ex.Message, "确定");
        }
        finally
        {
            handle.Close();
        }
    }

    private async Task LoadOverlayGpxAsync(string path)
    {
        var handle = ProgressPopup.Show("正在加载轨迹");
        try
        {
            GpxDocument gpx = await GpxSerializer.FromFileAsync(path);

            var overlay = MainMapView.Current.TrackOverlay;
            var extent = await overlay.LoadColoredGpxAsync(gpx);
            MainPage.Current.ClosePanel<TrackView>();
            await MainMapView.Current.ZoomToGeometryAsync(extent);
        }
        catch (Exception ex)
        {
            await MainPage.Current.DisplayAlert("加载失败", ex.Message, "确定");
        }
        finally
        {
            handle.Close();
        }
    }

    private async void ResumeButton_Clicked(object sender, EventArgs e)
    {
        var gpxs = ViewModel.GpxFiles;
        if (!gpxs.Any())
        {
            await MainPage.Current.DisplayAlert("无法继续", "不存在现有的轨迹", "确定");
            return;
        }

        var handle = ProgressPopup.Show("正在加载轨迹");
        StartTrack(gpxs[0].File.FullName, handle);
    }

    private void StartTrack(string resume = null, ProgressPopup popup = null)
    {
        if (resume != null)
        {
            TrackService.ResumeGpx = resume;
            TrackService.BeforeLoop = () => popup?.Close();
        }
#if ANDROID
        (Platform.CurrentActivity as MainActivity).StartTrackService();
#else
        throw new NotImplementedException();
#endif
        MainPage.Current.ClosePanel<TrackView>();
    }

    private async void StartTrackButton_Click(object sender, EventArgs e)
    {
        try
        {
            StartTrack();
            UpdateRunningState();
        }
        catch (Exception ex)
        {
            await MainPage.Current.DisplayAlert("开始记录轨迹失败", ex.Message, "确定");
        }
    }

    private void StopButton_Clicked(object sender, EventArgs e)
    {
        StopTrack();
        UpdateRunningState();
    }

    private void StopTrack()
    {
#if ANDROID
        (Platform.CurrentActivity as MainActivity).StopTrackService();
#else
        throw new NotImplementedException();
#endif
    }

    private async void LoadOtherGpx_Tapped(object sender, TappedEventArgs e)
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
        if (file != null)
        {
            await LoadGpxAsync(file);
        }
    }

    private async Task LoadGpxAsync(string file)
    {
        string[] actions = ["作为临时轨迹打开", "转换为图层"];
        var result = await MainPage.Current.DisplayActionSheet("打开轨迹", "取消", null, actions);
        int index = Array.IndexOf(actions, result);
        switch (index)
        {
            case 0:
                await LoadOverlayGpxAsync(file);
                break;
            case 1:
                await ConvertToLayerAsync(file);
                break;
        }
    }

    private void ClearLoadedTracks_Tapped(object sender, TappedEventArgs e)
    {
        //地图还没加载完时轨迹图层尚未创建，这里判空，避免点“移除轨迹”时直接空引用
        MainMapView.Current?.TrackOverlay?.Clear();
        MainPage.Current.ClosePanel<TrackView>();
    }

    private void TrackService_ExceptionThrown(object sender, ThreadExceptionEventArgs e)
    {
        MainThread.BeginInvokeOnMainThread(() =>
        {
            if (MainPage.Current.IsVisible)
            {
                MainPage.Current.DisplayAlert("轨迹记录失败", e.Exception.Message, "确定");
            }
        });
    }

    private async void TrackService_GpxSaved(object sender, TrackService.GpxSavedEventArgs e)
    {
        var gpxs = ViewModel.GpxFiles;
        if (gpxs.Count > 0 && gpxs[0].File.FullName == e.FilePath)
        {
            gpxs[0] = new GpxAndFileInfo(e.FilePath);
        }
        else
        {
            gpxs.Insert(0, new GpxAndFileInfo(e.FilePath));
        }

        try
        {
            await gpxs[0].LoadGpxAsync();
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"读取新保存的轨迹文件失败：{e.FilePath}；{ex}");
        }

        if (TrackService.Current == null)
        {
            await LoadOverlayGpxAsync(e.FilePath);
        }
    }

    private void TrackService_StaticPropertyChanged(object sender, EventArgs e)
    {
        MainThread.InvokeOnMainThreadAsync(UpdateRunningState);
        if (TrackService.Current == null)
        {
            TrackService.BeforeLoop = null;
        }
    }

    private void UpdateRunningState()
    {
        bool running = TrackService.Current != null;
        btnStart.IsVisible = !running;
        btnStop.IsVisible = running;
        btnResume.IsVisible = !running;
        btnResume.IsEnabled = ViewModel.GpxFiles.Count > 0;

        grdDetail.IsVisible = running;
        clvGpxList.IsVisible = !running;
        lblRecordingHint.IsVisible = running;

        lblRefresh.IsVisible = !running;
        lblLoadGpx.IsVisible = !running;
        lblClearGpx.IsVisible = !running;
    }
}
