using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using MapBoard.IO.Formats.Gps;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 轨迹面板的 ViewModel：GPX 列表、打开/删除/刷新、记录状态文案、开始/停止与继续。
    /// </summary>
    /// <remarks>
    /// 地图控件上的动作（把 GPX 叠加为临时轨迹、转换为图层、清除叠加）不能让共享层引用地图控件，
    /// 由视图实现 <see cref="ITrackMapHost"/>，在挂上 BindingContext 时赋给 <see cref="MapHost"/>；
    /// 其余业务（文件枚举、删除、确认、文案拼装、轨迹服务事件）都在这里，便于单测。
    /// </remarks>
    public sealed class TrackViewModel : MobileViewModelBase, IDisposable
    {
        private readonly ITrackService trackService;

        private readonly IMobileStoragePaths storagePaths;

        private readonly IDialogService dialogs;

        private readonly ILoadingService loading;

        private readonly INotificationService notifications;

        private readonly IMobileShell shell;

        private ObservableCollection<GpxFileItem> gpxFiles = new ObservableCollection<GpxFileItem>();

        private string status;

        private bool isRunning;

        private bool canResume;

        private bool isLoadingGpxFiles;

        /// <summary>
        /// 是否正在等待“开始记录”返回。启动失败时 Faulted 事件会先于开始命令的异常返回触发，
        /// 这里吞掉那次提示，避免同一次失败弹两个对话框（由 <see cref="StartAsync"/> 统一报错）。
        /// </summary>
        private bool isStartingTrack;

        public TrackViewModel(
            ITrackService trackService,
            IMobileStoragePaths storagePaths,
            IDialogService dialogs,
            ILoadingService loading,
            INotificationService notifications,
            IMobileShell shell)
        {
            this.trackService = trackService ?? throw new ArgumentNullException(nameof(trackService));
            this.storagePaths = storagePaths ?? throw new ArgumentNullException(nameof(storagePaths));
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.loading = loading ?? throw new ArgumentNullException(nameof(loading));
            this.notifications = notifications ?? throw new ArgumentNullException(nameof(notifications));
            this.shell = shell ?? throw new ArgumentNullException(nameof(shell));

            RefreshCommand = new AsyncRelayCommand(RefreshAsync);
            StartCommand = new AsyncRelayCommand(StartAsync);
            StopCommand = new AsyncRelayCommand(StopAsync);
            ResumeCommand = new AsyncRelayCommand(ResumeAsync);
            ClearOverlayCommand = new RelayCommand(ClearOverlay);
            OpenGpxFileCommand = new AsyncRelayCommand<string>(OpenGpxFileAsync);
            LoadGpxFileCommand = new AsyncRelayCommand<GpxFileItem>(LoadGpxFileAsync);
            DeleteGpxFileCommand = new AsyncRelayCommand<GpxFileItem>(DeleteGpxFileAsync);
            DeleteGpxFilesBeforeCommand = new AsyncRelayCommand<GpxFileItem>(DeleteGpxFilesBeforeAsync);

            trackService.RunningChanged += TrackService_RunningChanged;
            trackService.GpxSaved += TrackService_GpxSaved;
            trackService.Faulted += TrackService_Faulted;
            trackService.PropertyChanged += TrackService_PropertyChanged;

            RefreshRunningState();
            NotifyTrackDetailChanged();
        }

        /// <summary>
        /// 地图动作的宿主。由视图在挂上 BindingContext 时赋值；没有视图时命令会给出错误提示。
        /// </summary>
        public ITrackMapHost MapHost { get; set; }

        /// <summary>
        /// 刷新列表。
        /// </summary>
        public IAsyncRelayCommand RefreshCommand { get; }

        /// <summary>
        /// 开始记录轨迹。
        /// </summary>
        public IAsyncRelayCommand StartCommand { get; }

        /// <summary>
        /// 停止记录轨迹。
        /// </summary>
        public IAsyncRelayCommand StopCommand { get; }

        /// <summary>
        /// 继续上一次的轨迹。
        /// </summary>
        public IAsyncRelayCommand ResumeCommand { get; }

        /// <summary>
        /// 清除地图上的临时轨迹。
        /// </summary>
        public IRelayCommand ClearOverlayCommand { get; }

        /// <summary>
        /// 打开一个外部的 GPX 文件。
        /// </summary>
        public IAsyncRelayCommand<string> OpenGpxFileCommand { get; }

        /// <summary>
        /// 打开列表中的某条轨迹。
        /// </summary>
        public IAsyncRelayCommand<GpxFileItem> LoadGpxFileCommand { get; }

        /// <summary>
        /// 删除列表中的一条轨迹。
        /// </summary>
        public IAsyncRelayCommand<GpxFileItem> DeleteGpxFileCommand { get; }

        /// <summary>
        /// 删除列表中某条及其更早的轨迹。
        /// </summary>
        public IAsyncRelayCommand<GpxFileItem> DeleteGpxFilesBeforeCommand { get; }

        /// <summary>
        /// GPX 轨迹文件列表（按文件时间倒序，最多最近 50 条）。
        /// </summary>
        public ObservableCollection<GpxFileItem> GpxFiles
        {
            get => gpxFiles;
            private set
            {
                if (SetProperty(ref gpxFiles, value))
                {
                    UpdateCanResume();
                }
            }
        }

        /// <summary>
        /// 列表上方的状态提示；null 表示没有提示。
        /// </summary>
        public string Status
        {
            get => status;
            private set => SetProperty(ref status, value);
        }

        /// <summary>
        /// 是否正在记录轨迹。
        /// </summary>
        public bool IsRunning
        {
            get => isRunning;
            private set
            {
                if (SetProperty(ref isRunning, value))
                {
                    OnPropertyChanged(nameof(IsNotRunning));
                    UpdateCanResume();
                }
            }
        }

        /// <summary>
        /// “继续上次”按钮是否可用。
        /// </summary>
        public bool CanResume
        {
            get => canResume;
            private set => SetProperty(ref canResume, value);
        }

        /// <summary>
        /// 是否不在记录中（XAML 里用它控制“开始”一类控件的可见性）。
        /// </summary>
        public bool IsNotRunning => !IsRunning;

        /// <summary>
        /// 开始记录的时间文案。
        /// </summary>
        public string StartTimeText => trackService.StartTime.ToString("HH:mm:ss");

        /// <summary>
        /// 已记录时长的文案。
        /// </summary>
        public string DurationText => trackService.Duration.ToString("hh':'mm':'ss");

        /// <summary>
        /// 已记录的点数。
        /// </summary>
        public int PointsCount => trackService.PointsCount;

        /// <summary>
        /// 累计里程的文案。
        /// </summary>
        public string DistanceText => FormatDistance(trackService.TotalDistance);

        /// <summary>
        /// 卫星状态文案（定位成功数 / 总数）。
        /// </summary>
        public string GnssStatusText
            => trackService.GnssStatus == null
                ? "未知"
                : $"{trackService.GnssStatus.Fixed} / {trackService.GnssStatus.Total}";

        /// <summary>
        /// 最近定位点的经纬度文案（经度在前，与原实现一致）。
        /// </summary>
        public string LocationText
        {
            get
            {
                TrackLocationSnapshot location = trackService.CurrentLocation;
                if (location == null)
                {
                    return "未知";
                }
                return $"{FormatLongitude(location.Longitude)} {FormatLatitude(location.Latitude)}";
            }
        }

        /// <summary>
        /// 最近定位点的海拔文案。
        /// </summary>
        public string AltitudeText
        {
            get
            {
                double? altitude = trackService.CurrentLocation?.Altitude;
                return altitude.HasValue ? $"{altitude.Value:0.0} m" : "未知";
            }
        }

        /// <summary>
        /// 最近定位点的速度文案（米每秒 + 公里每小时）。
        /// </summary>
        public string SpeedText
        {
            get
            {
                double? speed = trackService.CurrentLocation?.Speed;
                return speed.HasValue ? $"{speed.Value:0.0} m/s   {speed.Value * 3.6:0.0} km/h" : "未知";
            }
        }

        /// <summary>
        /// 最近定位点的方向文案（角度 + 十六方位中文名）。
        /// </summary>
        public string CourseText
        {
            get
            {
                double? course = trackService.CurrentLocation?.Course;
                return course.HasValue ? $"{course.Value:0.0}°  {AngleToDirection(course.Value)}" : "未知";
            }
        }

        /// <summary>
        /// 最近定位点的精度文案。
        /// </summary>
        /// <remarks>
        /// 契约里的定位快照只有水平精度，没有垂直精度，所以这一行不再显示原实现里的“(V)”部分。
        /// </remarks>
        public string AccuracyText
        {
            get
            {
                double? accuracy = trackService.CurrentLocation?.Accuracy;
                return accuracy.HasValue ? $"{accuracy.Value:0.0} m (H)" : "未知";
            }
        }

        /// <summary>
        /// 打开面板时刷新：先按当前记录状态重算一次，再重新加载列表。
        /// </summary>
        /// <remarks>
        /// 每次都强制重算，避免卡在“记录中”把列表整块藏起来。
        /// </remarks>
        public async Task OnPanelOpenedAsync()
        {
            RefreshRunningState();
            await LoadGpxFilesAsync();
            RefreshRunningState();
        }

        /// <summary>
        /// 按 <see cref="ITrackService.IsRunning"/> 重算按钮/列表的可见性与“继续上次”的可执行性。
        /// </summary>
        public void RefreshRunningState()
        {
            IsRunning = trackService.IsRunning;
            UpdateCanResume();
        }

        /// <summary>
        /// 加载 GPX 列表。目录不存在、枚举失败、单个文件解析失败都转成 <see cref="Status"/> 文案，不抛异常。
        /// </summary>
        public async Task LoadGpxFilesAsync()
        {
            if (isLoadingGpxFiles)
            {
                return;
            }

            isLoadingGpxFiles = true;
            try
            {
                if (!Directory.Exists(storagePaths.TrackPath))
                {
                    GpxFiles = new ObservableCollection<GpxFileItem>();
                    Status = "轨迹目录不存在，请检查存储权限";
                    return;
                }

                List<string> paths;
                try
                {
                    paths = Directory
                        .EnumerateFiles(storagePaths.TrackPath, "*.gpx")
                        .OrderDescending()
                        .ToList();
                }
                catch (Exception ex)
                {
                    Status = $"读取轨迹列表失败：{ex.Message}";
                    Debug.WriteLine($"枚举轨迹目录失败：{storagePaths.TrackPath}；{ex}");
                    return;
                }

                var files = new List<GpxFileItem>();
                int failedCount = 0;
                foreach (var path in paths.Take(50))
                {
                    try
                    {
                        files.Add(new GpxFileItem(path));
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
                        Debug.WriteLine($"解析轨迹文件失败：{file.FilePath}；{ex}");
                    }
                }

                //一次性替换，避免边清空边添加时与列表布局撞车
                GpxFiles = new ObservableCollection<GpxFileItem>(files);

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

        /// <inheritdoc />
        public void Dispose()
        {
            trackService.RunningChanged -= TrackService_RunningChanged;
            trackService.GpxSaved -= TrackService_GpxSaved;
            trackService.Faulted -= TrackService_Faulted;
            trackService.PropertyChanged -= TrackService_PropertyChanged;
            MapHost = null;
        }

        private async Task RefreshAsync()
        {
            await LoadGpxFilesAsync();
            RefreshRunningState();
            if (!string.IsNullOrEmpty(Status))
            {
                await notifications.ShowAsync(Status);
            }
        }

        private async Task StartAsync()
        {
            isStartingTrack = true;
            try
            {
                await trackService.StartAsync();
                RefreshRunningState();
                shell.ClosePanel(MobilePanel.Track);
            }
            catch (Exception ex)
            {
                await dialogs.ShowErrorAsync(ex.Message, null, "开始记录轨迹失败");
            }
            finally
            {
                isStartingTrack = false;
            }
        }

        private async Task StopAsync()
        {
            try
            {
                trackService.Stop();
                RefreshRunningState();
            }
            catch (Exception ex)
            {
                await dialogs.ShowErrorAsync(ex.Message, null, "停止记录轨迹失败");
            }
        }

        private async Task ResumeAsync()
        {
            if (GpxFiles.Count == 0)
            {
                await dialogs.ShowInfoAsync("无法继续", "不存在现有的轨迹");
                return;
            }

            trackService.ResumeGpx = GpxFiles[0].FilePath;
            isStartingTrack = true;
            try
            {
                using (loading.Begin("正在加载轨迹"))
                {
                    await trackService.StartAsync();
                }
                RefreshRunningState();
                shell.ClosePanel(MobilePanel.Track);
            }
            catch (Exception ex)
            {
                await dialogs.ShowErrorAsync(ex.Message, null, "开始记录轨迹失败");
            }
            finally
            {
                isStartingTrack = false;
            }
        }

        private void ClearOverlay()
        {
            MapHost?.ClearOverlay();
            shell.ClosePanel(MobilePanel.Track);
        }

        private async Task OpenGpxFileAsync(string path)
        {
            if (string.IsNullOrEmpty(path))
            {
                return;
            }

            string[] actions = ["作为临时轨迹打开", "转换为图层"];
            int index = await dialogs.ShowActionSheetAsync("打开轨迹", actions);
            switch (index)
            {
                case 0:
                    await LoadOverlayAsync(path);
                    break;
                case 1:
                    await ConvertToLayerAsync(path);
                    break;
            }
        }

        private Task LoadGpxFileAsync(GpxFileItem file)
        {
            return file == null ? Task.CompletedTask : OpenGpxFileAsync(file.FilePath);
        }

        private async Task DeleteGpxFileAsync(GpxFileItem file)
        {
            if (file == null)
            {
                return;
            }

            if (!await dialogs.ShowYesNoAsync("删除轨迹", $"是否要删除{file.Name}？"))
            {
                return;
            }

            await DeleteGpxFilesAsync([file]);
        }

        private async Task DeleteGpxFilesBeforeAsync(GpxFileItem file)
        {
            if (file == null)
            {
                return;
            }

            List<GpxFileItem> gpxs = GpxFiles.Where(p => p.Time <= file.Time).ToList();
            if (!await dialogs.ShowYesNoAsync("删除轨迹", $"是否要删除{gpxs.Count}个轨迹？"))
            {
                return;
            }

            await DeleteGpxFilesAsync(gpxs);
        }

        /// <summary>
        /// 把 GPX 作为临时轨迹叠加到地图上。
        /// </summary>
        private async Task LoadOverlayAsync(string path)
        {
            try
            {
                using (loading.Begin("正在加载轨迹"))
                {
                    GpxDocument gpx = await GpxSerializer.FromFileAsync(path);
                    ITrackMapHost host = MapHost ?? throw new InvalidOperationException("地图尚未加载完成");
                    await host.LoadOverlayAsync(gpx);
                }
                shell.ClosePanel(MobilePanel.Track);
            }
            catch (Exception ex)
            {
                await dialogs.ShowErrorAsync(ex.Message, null, "加载失败");
            }
        }

        /// <summary>
        /// 把 GPX 转换为新的线图层。
        /// </summary>
        private async Task ConvertToLayerAsync(string path)
        {
            try
            {
                using (loading.Begin("正在转为图层"))
                {
                    //原实现是在进度框出现后立刻收起面板，转换在后台继续；这里保持同样的观感
                    shell.ClosePanel(MobilePanel.Track);
                    ITrackMapHost host = MapHost ?? throw new InvalidOperationException("地图尚未加载完成");
                    await host.ConvertToLayerAsync(path);
                }
            }
            catch (Exception ex)
            {
                await dialogs.ShowErrorAsync(ex.Message, null, "转换失败");
            }
        }

        /// <summary>
        /// 把若干 GPX 文件移动到 deleted 目录（不物理删除），无论成败都刷新列表。
        /// </summary>
        private async Task DeleteGpxFilesAsync(IReadOnlyList<GpxFileItem> files)
        {
            string deletedGpxDir = Path.Combine(storagePaths.TrackPath, "deleted");
            var missingCount = 0;
            var failedCount = 0;
            try
            {
                if (!Directory.Exists(deletedGpxDir))
                {
                    Directory.CreateDirectory(deletedGpxDir);
                }

                foreach (var gpx in files)
                {
                    var source = gpx.FilePath;
                    if (!File.Exists(source))
                    {
                        missingCount++;
                        continue;
                    }

                    try
                    {
                        var target = Path.Combine(deletedGpxDir, Path.GetFileName(source));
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
                Debug.WriteLine($"准备轨迹删除目录失败：{deletedGpxDir}；{ex}");
            }
            finally
            {
                //无论成功与否都刷新列表，避免把已经移走的条目留在界面上
                await LoadGpxFilesAsync();
                RefreshRunningState();
            }

            if (missingCount > 0 && failedCount == 0)
            {
                await notifications.ShowAsync("文件已不存在，列表已刷新");
            }
            else if (failedCount > 0)
            {
                await notifications.ShowAsync($"{failedCount} 个轨迹文件删除失败，列表已刷新");
            }
        }

        /// <summary>
        /// 轨迹保存完成后：更新列表首项，并在不在记录中时把新轨迹叠加到地图上。
        /// </summary>
        private async Task HandleGpxSavedAsync(GpxSavedEventArgs e)
        {
            try
            {
                GpxFileItem file = new GpxFileItem(e.FilePath);
                if (GpxFiles.Count > 0 && GpxFiles[0].FilePath == e.FilePath)
                {
                    GpxFiles[0] = file;
                }
                else
                {
                    GpxFiles.Insert(0, file);
                }
                UpdateCanResume();

                try
                {
                    await file.LoadGpxAsync();
                }
                catch (Exception ex)
                {
                    Debug.WriteLine($"读取新保存的轨迹文件失败：{e.FilePath}；{ex}");
                }

                if (!trackService.IsRunning)
                {
                    await LoadOverlayAsync(e.FilePath);
                }
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"处理新保存的轨迹文件失败：{e.FilePath}；{ex}");
            }
        }

        private void TrackService_RunningChanged(object sender, EventArgs e)
        {
            RefreshRunningState();
            NotifyTrackDetailChanged();
        }

        private void TrackService_GpxSaved(object sender, GpxSavedEventArgs e)
        {
            _ = HandleGpxSavedAsync(e);
        }

        private void TrackService_Faulted(object sender, Exception ex)
        {
            if (isStartingTrack)
            {
                // 启动阶段的失败由 StartAsync/ResumeAsync 的 catch 统一提示，这里只写调试日志
                Debug.WriteLine($"开始记录轨迹失败：{ex.Message}");
                return;
            }

            _ = ShowFaultAsync(ex);
        }

        private void TrackService_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(ITrackService.IsRunning))
            {
                RefreshRunningState();
            }
            NotifyTrackDetailChanged();
        }

        private async Task ShowFaultAsync(Exception ex)
        {
            try
            {
                await dialogs.ShowErrorAsync(ex.Message, null, "轨迹记录失败");
            }
            catch (Exception dialogException)
            {
                //提示本身失败时只能写调试输出，不能反过来把进程带崩
                Debug.WriteLine($"显示轨迹记录失败提示时出错：{dialogException}");
            }
        }

        private void NotifyTrackDetailChanged()
        {
            OnPropertyChanged(nameof(StartTimeText));
            OnPropertyChanged(nameof(DurationText));
            OnPropertyChanged(nameof(PointsCount));
            OnPropertyChanged(nameof(DistanceText));
            OnPropertyChanged(nameof(GnssStatusText));
            OnPropertyChanged(nameof(LocationText));
            OnPropertyChanged(nameof(AltitudeText));
            OnPropertyChanged(nameof(SpeedText));
            OnPropertyChanged(nameof(CourseText));
            OnPropertyChanged(nameof(AccuracyText));
        }

        private void UpdateCanResume()
        {
            CanResume = !IsRunning && GpxFiles.Count > 0;
        }

        private static string FormatDistance(double distance)
        {
            return distance > 1000 ? $"{distance / 1000:0.00} km" : $"{distance:0} m";
        }

        private static string FormatLongitude(double longitude)
        {
            return longitude >= 0 ? $"{longitude:0.00000}°E" : $"{-longitude:0.00000}°W";
        }

        private static string FormatLatitude(double latitude)
        {
            return latitude >= 0 ? $"{latitude:0.00000}°N" : $"{-latitude:0.00000}°S";
        }

        /// <summary>
        /// 把角度换算成十六方位中文名，与迁移前的转换器口径一致。
        /// </summary>
        private static string AngleToDirection(double angle)
        {
            angle += 11.25;
            string[] directions =
            [
                "北", "北偏东", "东北", "东偏北", "东", "东偏南", "东南", "南偏东",
                "南", "南偏西", "西南", "西偏南", "西", "西偏北", "西北", "北偏西", "北"
            ];
            int index = (int)(angle / 22.5);
            if (index < 0 || index >= directions.Length)
            {
                return "未知";
            }
            return directions[index];
        }
    }

    /// <summary>
    /// 轨迹面板需要视图代做的地图动作。
    /// </summary>
    /// <remarks>
    /// 共享层不能用地图控件，但“把 GPX 画到地图上”“转换为图层”“清除叠加”又必须以控件为宿主，
    /// 于是由视图实现这个接口并在挂上 BindingContext 时交给 <see cref="TrackViewModel.MapHost"/>。
    /// </remarks>
    public interface ITrackMapHost
    {
        /// <summary>
        /// 把 GPX 作为临时轨迹叠加到地图上，并缩放到其范围。
        /// </summary>
        Task LoadOverlayAsync(GpxDocument gpx);

        /// <summary>
        /// 把 GPX 转换为新的线图层，并缩放到其范围。
        /// </summary>
        Task ConvertToLayerAsync(string gpxPath);

        /// <summary>
        /// 清除地图上的临时轨迹。
        /// </summary>
        void ClearOverlay();
    }

    /// <summary>
    /// 轨迹列表里的一个 GPX 文件。
    /// </summary>
    /// <remarks>
    /// 对应原来安卓端的 <c>GpxAndFileInfo</c>：文件信息 + 解析出来的 GPX 元数据。
    /// 共享层拿不到安卓端的模型，所以在契约旁边放一个等价类型；文件属性在构造时取一次，
    /// <see cref="Gpx"/> 在 <see cref="LoadGpxAsync"/> 之后换成完整元数据。
    /// </remarks>
    public sealed class GpxFileItem : ObservableObject
    {
        private GpxDocument gpx;

        public GpxFileItem(string path)
        {
            if (string.IsNullOrEmpty(path))
            {
                throw new ArgumentException("轨迹文件路径不能为空", nameof(path));
            }

            FileInfo file = new FileInfo(path);
            FilePath = file.FullName;
            Name = Path.GetFileNameWithoutExtension(FilePath);
            Time = file.LastWriteTime;
            Gpx = new GpxDocument
            {
                Time = Time,
            };
        }

        /// <summary>
        /// 文件全路径。
        /// </summary>
        public string FilePath { get; }

        /// <summary>
        /// 不含扩展名的文件名。
        /// </summary>
        public string Name { get; }

        /// <summary>
        /// 文件的最后写入时间（列表排序和“删除更早的轨迹”用它）。
        /// </summary>
        public DateTime Time { get; }

        /// <summary>
        /// 轨迹元数据。
        /// </summary>
        public GpxDocument Gpx
        {
            get => gpx;
            private set => SetProperty(ref gpx, value);
        }

        /// <summary>
        /// 读取完整的 GPX 元数据。
        /// </summary>
        /// <remarks>
        /// 解析结果没有 &lt;time&gt; 时保留构造时写入的文件时间：轨迹列表直接绑 <see cref="Gpx"/> 的时间，
        /// 若整体替换成默认值，含 metadata 但没写时间的文件会显示 0001-01-01（R11）。
        /// </remarks>
        public async Task LoadGpxAsync()
        {
            GpxDocument loaded = await GpxSerializer.LoadMetadatasFromFileAsync(FilePath);
            if (loaded.Time == default)
            {
                loaded.Time = Time;
            }
            Gpx = loaded;
        }
    }
}
