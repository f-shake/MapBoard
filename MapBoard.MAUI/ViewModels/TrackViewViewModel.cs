using FzLib.Programming;
using MapBoard.IO;
using MapBoard.Models;
using MapBoard.Services;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;

namespace MapBoard.ViewModels;

public class TrackViewViewModel : INotifyPropertyChanged
{
    private ObservableCollection<GpxAndFileInfo> gpxFiles = new ObservableCollection<GpxAndFileInfo>();
    private bool isLoadingGpxFiles = false;
    private string status;

    private TrackService trackService;

    public TrackViewViewModel()
    {
        trackService = TrackService.Current;
        TrackService.CurrentChanged += TrackService_StaticPropertyChanged;
    }

    public event PropertyChangedEventHandler PropertyChanged;

    public ObservableCollection<GpxAndFileInfo> GpxFiles
    {
        get => gpxFiles;
        set => this.SetValueAndNotify(ref gpxFiles, value, nameof(GpxFiles));
    }

    public string Status
    {
        get => status;
        set => this.SetValueAndNotify(ref status, value, nameof(Status));
    }

    public TrackService TrackService
    {
        get => trackService;
        set => this.SetValueAndNotify(ref trackService, value, nameof(TrackService));
    }

    public async Task LoadGpxFilesAsync()
    {
        if (isLoadingGpxFiles)
        {
            return;
        }

        isLoadingGpxFiles = true;
        try
        {
            if (!Directory.Exists(FolderPaths.TrackPath))
            {
                GpxFiles = new ObservableCollection<GpxAndFileInfo>();
                Status = "轨迹目录不存在，请检查存储权限";
                return;
            }

            List<string> paths;
            try
            {
                paths = Directory
                    .EnumerateFiles(FolderPaths.TrackPath, "*.gpx")
                    .OrderDescending()
                    .ToList();
            }
            catch (Exception ex)
            {
                Status = $"读取轨迹列表失败：{ex.Message}";
                Debug.WriteLine($"枚举轨迹目录失败：{FolderPaths.TrackPath}；{ex}");
                return;
            }

            var files = new List<GpxAndFileInfo>();
            int failedCount = 0;
            foreach (var path in paths.Take(50))
            {
                try
                {
                    files.Add(new GpxAndFileInfo(path));
                }
                catch (Exception ex)
                {
                    failedCount++;
                    Debug.WriteLine($"读取轨迹文件信息失败：{path}；{ex}");
                }
            }

            foreach (var file in files)
            {
                try
                {
                    await file.LoadGpxAsync();
                }
                catch (Exception ex)
                {
                    failedCount++;
                    Debug.WriteLine($"解析轨迹文件失败：{file.File.FullName}；{ex}");
                }
            }

            //一次性替换，避免边清空边添加时与列表布局撞车
            GpxFiles = new ObservableCollection<GpxAndFileInfo>(files);

            var messages = new List<string>();
            if (paths.Count > 50)
            {
                messages.Add("仅显示最近 50 条");
            }
            if (failedCount > 0)
            {
                messages.Add($"{failedCount} 个轨迹文件无法读取");
            }
            Status = messages.Count == 0 ? null : string.Join("；", messages);
        }
        finally
        {
            isLoadingGpxFiles = false;
        }
    }

    private void TrackService_StaticPropertyChanged(object sender, EventArgs e)
    {
        TrackService = TrackService.Current;
    }
}
