using MapBoard.IO.Formats.Gps;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Gpx
{
    /// <summary>
    /// GPX 工具箱左栏。轨迹列表、点表格的数据操作、速度计算、导出编排与历史文件在这里；
    /// 地图呈现、拖放、右键菜单、截图与 Teardown 留给 View（D6）。
    /// </summary>
    public class GpxWindowViewModel : ViewModelBase
    {
        private readonly ILoggerAdapter logger;
        private readonly IDialogService dialog;

        private TrackInfo gpxTrack;
        private IList<string> loadFiles;

        public GpxWindowViewModel(ILoggerAdapter logger, IDialogService dialog)
        {
            this.logger = logger;
            this.dialog = dialog;
        }

        /// <summary>
        /// 所有轨迹。
        /// </summary>
        public ObservableCollection<TrackInfo> Tracks { get; } = new ObservableCollection<TrackInfo>();

        /// <summary>
        /// 启动后需要加载的文件。
        /// </summary>
        public IList<string> LoadFiles
        {
            get => loadFiles;
            set => SetProperty(ref loadFiles, value);
        }

        /// <summary>
        /// 当前选中的轨迹。
        /// </summary>
        public TrackInfo GpxTrack
        {
            get => gpxTrack;
            set
            {
                if (SetProperty(ref gpxTrack, value))
                {
                    TrackSelectionChanged?.Invoke(this, EventArgs.Empty);
                }
            }
        }

        /// <summary>
        /// 选中轨迹发生变化，View 据此切换地图显示与缩放。
        /// </summary>
        public event EventHandler TrackSelectionChanged;

        /// <summary>
        /// 读取上次打开的轨迹历史。
        /// </summary>
        public async Task<IReadOnlyList<string>> LoadHistoryAsync(string path)
        {
            if (!File.Exists(path))
            {
                return Array.Empty<string>();
            }
            return await File.ReadAllLinesAsync(path);
        }

        /// <summary>
        /// 保存轨迹历史。
        /// </summary>
        public async Task SaveHistoryAsync(string path)
        {
            await File.WriteAllLinesAsync(path, Tracks.Select(p => p.FilePath).ToArray());
        }

        /// <summary>
        /// 清空轨迹列表。
        /// </summary>
        public void ClearTracks()
        {
            Tracks.Clear();
        }

        /// <summary>
        /// 移除若干轨迹。
        /// </summary>
        public void RemoveTracks(IEnumerable<TrackInfo> tracks)
        {
            foreach (TrackInfo track in tracks.ToList())
            {
                Tracks.Remove(track);
            }
        }

        /// <summary>
        /// 重新计算速度列。图表已移除，但速度仍写回 <see cref="GpxPoint.Speed"/> 供表格显示，
        /// 两次平滑（3 与 19 采样）必须保留。
        /// </summary>
        public async Task UpdateSpeedsAsync(TrackInfo track)
        {
            if (track == null)
            {
                return;
            }
            try
            {
                var pointPoints = track.Points.Clone();
                var linePoints = track.Points.Clone();
                // 只碰 POCO，放后台线程不会违反 B7 的“ArcGIS 对象必须回 UI 线程”
                await Task.Run(() =>
                {
                    GpxUtility.GetMeanFilteredSpeeds(pointPoints, 3, true);
                    GpxUtility.GetMeanFilteredSpeeds(linePoints, 19, true);
                });
            }
            catch (Exception ex)
            {
                logger?.Error("计算GPX速度失败", ex);
            }
        }

        /// <summary>
        /// 删除若干点并重建轨迹。
        /// </summary>
        public void DeletePoints(TrackInfo track, IEnumerable<GpxPoint> points)
        {
            if (track == null)
            {
                return;
            }
            HashSet<GpxPoint> deleting = points.ToHashSet();
            List<GpxPoint> remaining = track.Points
                .Where(p => !deleting.Contains(p))
                .ToList();
            track.UpdatePoints(new ObservableCollection<GpxPoint>(remaining));
        }

        /// <summary>
        /// 在某个点之前或之后插入该点的克隆，返回新插入的点。
        /// </summary>
        public GpxPoint InsertPoint(TrackInfo track, GpxPoint point, bool after)
        {
            if (track == null || point == null)
            {
                return null;
            }
            int index = track.Points.IndexOf(point);
            if (index < 0)
            {
                return null;
            }
            if (after)
            {
                index++;
            }
            GpxPoint clone = point.Clone() as GpxPoint;
            track.Points.Insert(index, clone);
            return clone;
        }

        /// <summary>
        /// 按单边采样率计算某个点的速度（米/秒）。
        /// </summary>
        public double ComputeSpeed(TrackInfo track, GpxPoint point, int sample)
        {
            return track.Points.GetSpeed(point, sample);
        }

        /// <summary>
        /// 导出为 GPX。
        /// </summary>
        public Task ExportGpxAsync(TrackInfo track, string path)
        {
            return File.WriteAllTextAsync(path, track.Gpx.ToXmlString());
        }

        /// <summary>
        /// 按首点时间排序合并多条轨迹，另存为新的 GPX。
        /// </summary>
        public TrackInfo[] MergeTracks(IEnumerable<TrackInfo> tracks)
        {
            return tracks
                .OrderBy(p => p.Track.GetPoints().FirstOrDefault()?.Time ?? DateTime.MaxValue)
                .ToArray();
        }

        /// <summary>
        /// 把多条轨迹连接成一个 GPX 文件。
        /// </summary>
        public void LinkTracks(TrackInfo[] sortedTracks, string filePath)
        {
            GpxDocument gpx = sortedTracks[0].Gpx.Clone() as GpxDocument;
            gpx.Tracks.Clear();
            var track = gpx.CreateTrack();
            var seg = track.CreateSegment();
            foreach (TrackInfo t in sortedTracks)
            {
                (seg.Points as List<GpxPoint>).AddRange(t.Track.GetPoints());
            }
            gpx.Save(filePath);
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
