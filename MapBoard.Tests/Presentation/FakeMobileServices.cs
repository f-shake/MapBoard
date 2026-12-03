using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using System.Threading.Tasks;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 安卓设置的假实现：属性直接存字段，<see cref="Save"/> 只记次数。
    /// </summary>
    public sealed class FakeMobileSettings : IMobileSettingsService
    {
        private bool autoQuit;
        private bool canRotate;
        private bool enableBasemapCache;
        private bool groupLayers;
        private string lastCrashFile;
        private double maxScale = 100;
        private bool screenAlwaysOn;
        private int trackMinDistance = 2;
        private int trackMinTimeSpan = 2;
        private int trackNotificationUpdateTimeSpan = 10;
        private bool useReticleInDraw;
        private bool useReticleInMeasure;
        private List<BaseLayerInfo> baseLayers = new List<BaseLayerInfo>();

        public event PropertyChangedEventHandler PropertyChanged;

        public int SaveCount { get; private set; }

        public bool AutoQuit { get => autoQuit; set => Set(ref autoQuit, value, nameof(AutoQuit)); }

        public List<BaseLayerInfo> BaseLayers { get => baseLayers; set => Set(ref baseLayers, value, nameof(BaseLayers)); }

        public bool CanRotate { get => canRotate; set => Set(ref canRotate, value, nameof(CanRotate)); }

        public bool EnableBasemapCache { get => enableBasemapCache; set => Set(ref enableBasemapCache, value, nameof(EnableBasemapCache)); }

        public bool GroupLayers { get => groupLayers; set => Set(ref groupLayers, value, nameof(GroupLayers)); }

        public string LastCrashFile { get => lastCrashFile; set => Set(ref lastCrashFile, value, nameof(LastCrashFile)); }

        public double MaxScale { get => maxScale; set => Set(ref maxScale, value, nameof(MaxScale)); }

        public bool ScreenAlwaysOn { get => screenAlwaysOn; set => Set(ref screenAlwaysOn, value, nameof(ScreenAlwaysOn)); }

        public int TrackMinDistance { get => trackMinDistance; set => Set(ref trackMinDistance, value, nameof(TrackMinDistance)); }

        public int TrackMinTimeSpan { get => trackMinTimeSpan; set => Set(ref trackMinTimeSpan, value, nameof(TrackMinTimeSpan)); }

        public int TrackNotificationUpdateTimeSpan { get => trackNotificationUpdateTimeSpan; set => Set(ref trackNotificationUpdateTimeSpan, value, nameof(TrackNotificationUpdateTimeSpan)); }

        public bool UseReticleInDraw { get => useReticleInDraw; set => Set(ref useReticleInDraw, value, nameof(UseReticleInDraw)); }

        public bool UseReticleInMeasure { get => useReticleInMeasure; set => Set(ref useReticleInMeasure, value, nameof(UseReticleInMeasure)); }

        public void Save()
        {
            SaveCount++;
        }

        private void Set<T>(ref T field, T value, string name)
        {
            if (EqualityComparer<T>.Default.Equals(field, value))
            {
                return;
            }
            field = value;
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(name));
        }
    }

    /// <summary>
    /// 轨迹门面的假实现：测试里手动驱动状态与事件。
    /// </summary>
    public sealed class FakeTrackService : ITrackService
    {
        private bool isRunning;
        private TimeSpan duration;
        private double totalDistance;
        private int pointsCount;
        private DateTime startTime = new DateTime(2026, 1, 1, 8, 0, 0);
        private DateTime updateTime = new DateTime(2026, 1, 1, 9, 0, 0);
        private string resumeGpx;

        public event EventHandler RunningChanged;

        public event EventHandler<GpxSavedEventArgs> GpxSaved;

        public event EventHandler<Exception> Faulted;

        public event PropertyChangedEventHandler PropertyChanged;

        public int StartCount { get; private set; }

        public int StopCount { get; private set; }

        public bool IsRunning => isRunning;

        public TimeSpan Duration => duration;

        public double TotalDistance => totalDistance;

        public int PointsCount => pointsCount;

        public DateTime StartTime => startTime;

        public DateTime UpdateTime => updateTime;

        public GnssStatusInfo GnssStatus { get; set; }

        public double? CurrentSpeed { get; set; }

        public TrackLocationSnapshot CurrentLocation { get; set; }

        public string ResumeGpx { get => resumeGpx; set => resumeGpx = value; }

        public Task StartAsync()
        {
            StartCount++;
            SetRunning(true);
            return Task.CompletedTask;
        }

        public void Stop()
        {
            StopCount++;
            SetRunning(false);
        }

        /// <summary>
        /// 把门面切到“正在记录”并给出一组展示用的数值。
        /// </summary>
        public void SimulateRunning(TimeSpan? duration = null, double? distance = null, int? points = null)
        {
            if (duration.HasValue)
            {
                this.duration = duration.Value;
            }
            if (distance.HasValue)
            {
                totalDistance = distance.Value;
            }
            if (points.HasValue)
            {
                pointsCount = points.Value;
            }
            SetRunning(true);
        }

        /// <summary>
        /// 触发一次保存成功事件。
        /// </summary>
        public void RaiseGpxSaved(string path)
        {
            GpxSaved?.Invoke(this, new GpxSavedEventArgs(path));
        }

        /// <summary>
        /// 触发一次记录异常事件。
        /// </summary>
        public void RaiseFaulted(Exception exception)
        {
            Faulted?.Invoke(this, exception);
        }

        private void SetRunning(bool value)
        {
            if (isRunning == value)
            {
                return;
            }
            isRunning = value;
            RunningChanged?.Invoke(this, EventArgs.Empty);
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(IsRunning)));
        }
    }

    /// <summary>
    /// 安全区的假实现。
    /// </summary>
    public sealed class FakeSafeAreaService : ISafeAreaService
    {
        private SafeAreaInsets insets = SafeAreaInsets.Zero;

        public event EventHandler<SafeAreaInsets> Changed;

        public SafeAreaInsets Insets => insets;

        public void Update(SafeAreaInsets value)
        {
            insets = value;
            Changed?.Invoke(this, value);
        }
    }

    /// <summary>
    /// 页面外壳的假实现：记录面板状态、权限与提示。
    /// </summary>
    public sealed class FakeMobileShell : IMobileShell
    {
        private readonly HashSet<MobilePanel> opened = new HashSet<MobilePanel>();

        public List<string> Toasts { get; } = new List<string>();

        public bool LocationPermissionGranted { get; set; } = true;

        public bool NotificationPermissionGranted { get; set; } = true;

        public int OpenCount { get; private set; }

        public int CloseCount { get; private set; }

        public bool IsPanelOpen(MobilePanel panel) => opened.Contains(panel);

        public bool IsAnyTransientPanelOpen() => opened.Count > 0;

        public void OpenPanel(MobilePanel panel)
        {
            OpenCount++;
            opened.Add(panel);
        }

        public void ClosePanel(MobilePanel panel)
        {
            CloseCount++;
            opened.Remove(panel);
        }

        public void TogglePanel(MobilePanel panel)
        {
            if (opened.Contains(panel))
            {
                ClosePanel(panel);
            }
            else
            {
                OpenPanel(panel);
            }
        }

        public void CloseAllPanels()
        {
            opened.Clear();
        }

        public Task<bool> RequestLocationPermissionAsync() => Task.FromResult(LocationPermissionGranted);

        public Task<bool> RequestNotificationPermissionAsync() => Task.FromResult(NotificationPermissionGranted);

        public Task ShowToastAsync(string message)
        {
            Toasts.Add(message);
            return Task.CompletedTask;
        }
    }

    /// <summary>
    /// 地图门面的假实现：记录调用，状态可外部驱动。
    /// </summary>
    public sealed class FakeMobileMapService : IMobileMapService
    {
        public event EventHandler StatusChanged;

        public MapViewStatus Status { get; set; } = MapViewStatus.Ready;

        public bool IsLoaded { get; set; } = true;

        private readonly List<IMapLayerInfo> visibleLayers = new List<IMapLayerInfo>();

        public IReadOnlyList<IMapLayerInfo> VisibleLayers => visibleLayers;

        /// <summary>
        /// 可变的图层列表，测试里往里加图层。
        /// </summary>
        public List<IMapLayerInfo> VisibleLayersMutable => visibleLayers;

        public List<double> ZoomedToLengths { get; } = new List<double>();

        public int MeasureLengthCount { get; private set; }

        public int MeasureAreaCount { get; private set; }

        public int ClearSelectionCount { get; private set; }

        public int InitializeLocationCount { get; private set; }

        public Func<global::Esri.ArcGISRuntime.Geometry.Geometry, Task> ZoomHandler { get; set; }

        public Task ZoomToGeometryAsync(global::Esri.ArcGISRuntime.Geometry.Geometry geometry)
        {
            ZoomedToLengths.Add(geometry?.ToJson()?.Length ?? 0);
            return ZoomHandler == null ? Task.CompletedTask : ZoomHandler(geometry);
        }

        public void StartMeasureLength()
        {
            MeasureLengthCount++;
        }

        public void StartMeasureArea()
        {
            MeasureAreaCount++;
        }

        public void ClearSelection()
        {
            ClearSelectionCount++;
        }

        public Task InitializeLocationDisplayAsync()
        {
            InitializeLocationCount++;
            return Task.CompletedTask;
        }

        /// <summary>
        /// 驱动一次状态变化。
        /// </summary>
        public void RaiseStatus(MapViewStatus status)
        {
            Status = status;
            StatusChanged?.Invoke(this, EventArgs.Empty);
        }
    }

    /// <summary>
    /// 长任务遮罩的假实现：只记 Begin/Dispose。
    /// </summary>
    public sealed class FakeLoadingService : ILoadingService
    {
        public List<string> Messages { get; } = new List<string>();

        public int BeginCount => Messages.Count;

        public int DisposeCount { get; private set; }

        public IDisposable Begin(string message = null)
        {
            Messages.Add(message);
            return new Handle(this);
        }

        private sealed class Handle : IDisposable
        {
            private readonly FakeLoadingService owner;

            public Handle(FakeLoadingService owner)
            {
                this.owner = owner;
            }

            public void Dispose()
            {
                owner.DisposeCount++;
            }
        }
    }

    /// <summary>
    /// 轻提示的假实现。
    /// </summary>
    public sealed class FakeNotificationService : INotificationService
    {
        public List<string> Messages { get; } = new List<string>();

        public List<string> Errors { get; } = new List<string>();

        public Task ShowAsync(string text, NotificationLevel level = NotificationLevel.Info)
        {
            Messages.Add(text);
            return Task.CompletedTask;
        }

        public Task ShowErrorAsync(string text)
        {
            Errors.Add(text);
            return Task.CompletedTask;
        }
    }

    /// <summary>
    /// 目录路径的假实现：指向一个临时目录，测试可以自己往里放文件。
    /// </summary>
    public sealed class FakeMobileStoragePaths : IMobileStoragePaths, IDisposable
    {
        private readonly string root = Path.Combine(Path.GetTempPath(), "MapBoardTests", "b11-" + Guid.NewGuid().ToString("N"));

        public FakeMobileStoragePaths()
        {
            Directory.CreateDirectory(root);
        }

        public string PackagePath => Path.Combine(root, "Package");

        public string TrackPath => Path.Combine(root, "Track");

        public string LogsPath => Path.Combine(root, "Logs");

        public string ConfigPath => Path.Combine(root, "config.json");

        public string DataPath => Path.Combine(root, "Data");

        public string BackupPath => Path.Combine(root, "Backup");

        public string CachePath => Path.Combine(root, "Cache");

        public string RecordsPath => null;

        public string TrackHistoryPath => null;

        /// <summary>
        /// 建出用到的子目录（轨迹/日志）。
        /// </summary>
        public void EnsureDirectories()
        {
            Directory.CreateDirectory(TrackPath);
            Directory.CreateDirectory(LogsPath);
        }

        public void Dispose()
        {
            try
            {
                if (Directory.Exists(root))
                {
                    Directory.Delete(root, true);
                }
            }
            catch (IOException)
            {
                // 临时目录清理失败不影响测试结论
            }
        }
    }
}
