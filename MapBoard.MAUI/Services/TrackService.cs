
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Symbology;
using Esri.ArcGISRuntime.UI;
using FzLib.Programming;
using MapBoard.Diagnostics;
using MapBoard.IO;
using MapBoard.IO.Formats.Gps;
using MapBoard.Mapping;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using XmpCore.Impl;

namespace MapBoard.Services
{
    /**
     * 对于没有各种限制的Windows来说，只要使用这个类，调用Start开始，Stop结束即可
     * 但是Android需要把这个类挂在Service下面才合理。
     * 用JAVA写的时候，挂在Activity下面一会就被杀了，或者关屏后不再记录，所以需要在Service下面处理。
     * 虽然不清楚MAUI如何，但也用了相同的方法。
     * 对于Android，要开始记录轨迹时，调用MainActivity下的StartTrackService()，
     * 来启动AndroidTrackService前台服务，并绑定服务。
     * 通过AndroidServiceConnection类来实现Service和Activity的交互。
     * 绑定成功后，AndroidServiceConnection下的OnServiceConnected方法会被调用，
     * 这个方法会从AndroidTrackServiceBinder对象中拿到AndroidTrackService服务对象，
     * 如果AndroidTrackService中的TrackService对象为空，说明是第一次绑定，那么就建立这个对象，
     * 然后调用TrackService.Start()来开始记录轨迹。
     * 如果不为空，那么说明时Activity被杀后重新和Servcice建立联系。
     * 需要停止记录时，调用MainActivity下的StopTrackService()来实现。
     * StopTrackService做了两件事，解绑和停止服务。
     * 在AndroidTrackService的OnDestroy()方法下，调用了TrackService.Stop()，实现轨迹记录的停止。
     * AndroidTrackService开始后，还会初始化AndroidGnssHelper类，
     * 这个类拥抱LocationManager来读取卫星详细信息。
     * 然后在卫星信息改变时，调用TrackService.UpdateGnssStatus进行更新。
     */

    public abstract class TrackService : INotifyPropertyChanged
    {

        private readonly IMapViewAccessor mapViewAccessor;

        private readonly IMobileSettingsService settings;

        private readonly IFolderPaths folderPaths;

        private bool canUpdate = false;
        private GnssStatusInfo gnssStatus;
        private GpxDocument gpx = new GpxDocument();
        private GpxTrack gpxTrack;
        private Location lastLocation;

        /// <summary>
        /// 上一个记录的位置
        /// </summary>
        private Location lastRecordLocation = null;

        private int pointsCount;
        private bool running = false;
        private DateTime startTime = DateTime.Now;
        private double totalDistance;
        private DateTime updateTime = DateTime.Now;

        protected TrackService(IMapViewAccessor mapViewAccessor, IMobileSettingsService settings, IFolderPaths folderPaths)
        {
            this.mapViewAccessor = mapViewAccessor ?? throw new ArgumentNullException(nameof(mapViewAccessor));
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.folderPaths = folderPaths ?? throw new ArgumentNullException(nameof(folderPaths));
            //服务可能在地图加载完成之前就连接（例如 Activity 重建后立刻 BindService），
            //此时轨迹图层还不存在，跳过清理即可；StartAsync() 里还会再清理一次。
            TrackOverlay?.Clear();
        }

        /// <summary>
        /// 开始/停止记录时触发。
        /// </summary>
        public event EventHandler RunningChanged;

        /// <summary>
        /// 记录过程中出现无法就地处理的异常（保存失败等）。
        /// </summary>
        public event EventHandler<Exception> Faulted;

        /// <summary>
        /// 一条轨迹保存完成。
        /// </summary>
        public event EventHandler<GpxSavedEventArgs> GpxSaved;

        public event PropertyChangedEventHandler PropertyChanged;

        /// <summary>
        /// 当前是否正在记录。
        /// </summary>
        public bool IsRunning => running;

        /// <summary>
        /// 最近一个定位点的速度（米每秒）；没有定位或未知时为 null。
        /// </summary>
        public double? CurrentSpeed => LastLocation?.Speed;

        /// <summary>
        /// 最近一个定位点的快照（界面要显示的值）。
        /// </summary>
        public TrackLocationSnapshot CurrentLocation => LastLocation == null
            ? null
            : new TrackLocationSnapshot
            {
                Latitude = LastLocation.Latitude,
                Longitude = LastLocation.Longitude,
                Altitude = LastLocation.Altitude,
                Accuracy = LastLocation.Accuracy,
                Speed = LastLocation.Speed,
                Course = LastLocation.Course,
            };

        /// <summary>
        /// 设置恢复记录的轨迹文件，当调用 StartAsync 时，若该值非null，则会读取该文件然后继续记录
        /// </summary>
        public string ResumeGpx { get; set; }
        public TimeSpan Duration => UpdateTime - StartTime;

        /// <summary>
        /// GNSS状态信息
        /// </summary>
        public GnssStatusInfo GnssStatus
        {
            get => gnssStatus;
            set => this.SetValueAndNotify(ref gnssStatus, value, nameof(GnssStatus));
        }

        /// <summary>
        /// 最后一个采集的位置
        /// </summary>
        public Location LastLocation
        {
            get => lastLocation;
            private set => this.SetValueAndNotify(ref lastLocation, value, nameof(LastLocation));
        }
        /// <summary>
        /// 已经记录的点数量
        /// </summary>
        public int PointsCount
        {
            get => pointsCount;
            set => this.SetValueAndNotify(ref pointsCount, value, nameof(PointsCount));
        }

        /// <summary>
        /// 开始记录的时间
        /// </summary>
        public DateTime StartTime
        {
            get => startTime;
            private set => this.SetValueAndNotify(ref startTime, value, nameof(StartTime));
        }
        /// <summary>
        /// 总里程
        /// </summary>
        public double TotalDistance
        {
            get => totalDistance;
            private set => this.SetValueAndNotify(ref totalDistance, value, nameof(TotalDistance));
        }

        /// <summary>
        /// 位置更新时间
        /// </summary>
        public DateTime UpdateTime
        {
            get => updateTime;
            private set => this.SetValueAndNotify(ref updateTime, value, nameof(UpdateTime), nameof(Duration));
        }

        /// <summary>
        /// 轨迹绘制图层。地图加载完成前为 null（服务可能先于地图连接），每次使用时现取；
        /// 地图就绪后由既有的 MainMapView.LoadAsync 创建，后续定位点自然开始绘制。
        /// </summary>
        private TrackOverlayHelper TrackOverlay => mapViewAccessor.Active?.TrackOverlay;

        protected abstract void BeginListening();

        protected abstract void EndListening();

        public async Task StartAsync()
        {

            if (running)
            {
                throw new Exception("单个实例不可多次开始记录轨迹");
            }
            running = true;
            RunningChanged?.Invoke(this, EventArgs.Empty);

            try
            {
                TrackOverlay?.Clear();

                string backupDir = Path.Combine(folderPaths.TrackPath, "backup");
                if (!Directory.Exists(backupDir))
                {
                    Directory.CreateDirectory(backupDir);
                }
                BeginListening();

                if (ResumeGpx != null)
                {
                    gpx = await GpxSerializer.FromFileAsync(ResumeGpx);
                    ResumeGpx = null;
                    gpxTrack = gpx.Tracks[0];
                    StartTime = gpx.Time;
                    PointsCount = gpxTrack.GetPointsCount();
                    //地图还没加载完成时没有轨迹图层，跳过绘制；轨迹照常写入 GPX，
                    //地图就绪后的定位点会从当前位置自动开始绘制。
                    TrackOverlayHelper overlay = TrackOverlay;
                    if (overlay != null)
                    {
                        await overlay.LoadColoredGpxAsync(gpx);
                    }
                }
                else
                {
                    gpxTrack = gpx.CreateTrack();
                    gpx.Time = StartTime = DateTime.Now;
                    gpx.Name = DateTime.Today.ToString("yyyyMMdd") + "轨迹";
                    gpx.Creator = AppInfo.Name;
                }

                canUpdate = true;
            }
            catch (Exception ex)
            {
                Stop();
                Faulted?.Invoke(this, ex);
            }
        }

        public void Stop()
        {
            if (!running)
            {
                return;
            }
            running = false;
            RunningChanged?.Invoke(this, EventArgs.Empty);
            try
            {
                EndListening();
                if (SaveGpx())
                {
                    GpxSaved?.Invoke(this, new GpxSavedEventArgs(GetGpxFilePath(false)));
                }
            }
            catch (Exception ex)
            {
                // D22：以前这里空 catch，保存失败时用户以为轨迹已保存。
                // 现在写日志并复用既有的失败提示通道（TrackView 订阅后弹「轨迹记录失败」）。
                MauiLog.Write("track-errors.log", $"轨迹保存失败：{GetGpxFilePath(false)}；{ex}");
                Faulted?.Invoke(this, ex);
            }
        }

        public async Task UpdateLocationAsync(Location location)
        {
            if (!canUpdate || !running)
            {
                return;
            }
            UpdateTime = DateTime.Now;

            if (location == null)
            {
                throw new Exception("无法获取位置");
            }

            if (LastLocation == null)
            {
                lastRecordLocation = location;
                LastLocation = location;
            }
            var distance = Location.CalculateDistance(location, lastRecordLocation, DistanceUnits.Kilometers) * 1000;
            if (PointsCount == 0 || distance > settings.TrackMinDistance)
            {
                TotalDistance += distance;
                //地图还没加载完成时没有轨迹图层，先只记录；地图就绪后再画
                TrackOverlay?.AddPoint(location.Longitude, location.Latitude, location.Timestamp.LocalDateTime, location.Speed ?? 0d, location.Altitude);
                UpdateGpx(location);
                lastRecordLocation = location;
                PointsCount++;
            }
            if (LastLocation.Longitude == location.Longitude && LastLocation.Latitude == location.Latitude && LastLocation.Altitude == location.Altitude)
            {
                location.Speed = 0;
            }
            LastLocation = location;
        }
        private string GetGpxFilePath(bool backup)
        {
            if (backup)
            {
                return Path.Combine(folderPaths.TrackPath, "backup", $"{StartTime:yyyyMMdd-HHmmss}.gpx");
            }
            return Path.Combine(folderPaths.TrackPath, $"{StartTime:yyyyMMdd-HHmmss}.gpx");
        }

        private bool SaveGpx()
        {
            if (gpxTrack != null && gpxTrack.GetPointsCount() >= 4)
            {
                string gpxFile = GetGpxFilePath(false);
                if (File.Exists(gpxFile))
                {
                    string backupFile = GetGpxFilePath(true);
                    File.Copy(gpxFile, backupFile, true);
                }
                File.WriteAllText(GetGpxFilePath(false), gpx.ToXmlString());
                return true;
            }
            return false;
        }

        private void UpdateGpx(Location location)
        {
            try
            {
                GpxPoint point = new GpxPoint(location.Longitude, location.Latitude, location.Altitude, location.Timestamp.LocalDateTime);
                if (location.Accuracy.HasValue)
                {
                    point.Extensions.Add(nameof(location.Accuracy), location.Accuracy.ToString());
                }
                if (location.VerticalAccuracy.HasValue)
                {
                    point.Extensions.Add(nameof(location.VerticalAccuracy), location.VerticalAccuracy.ToString());
                }
                if (location.Course.HasValue)
                {
                    point.Extensions.Add(nameof(location.Course), location.Course.ToString());
                }
                if (location.Speed.HasValue)
                {
                    point.Extensions.Add(nameof(location.Speed), location.Speed.ToString());
                }
                if (gpxTrack.Segments.Count == 0)
                {
                    gpxTrack.CreateSegment();
                }
                gpxTrack.Segments[^1].Points.Add(point);

                if (gpxTrack.GetPointsCount() % 10 == 0)
                {
                    SaveGpx();
                }
            }
            catch (Exception ex)
            {
                // 这里原本是 catch + throw 的无意义包装；留下日志再上抛，便于定位是写文件还是几何转换失败
                MauiLog.Write("track-errors.log", $"写入轨迹点失败：{ex}");
                throw;
            }
        }
    }
}
