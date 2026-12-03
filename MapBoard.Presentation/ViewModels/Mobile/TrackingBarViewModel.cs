using MapBoard.Presentation.Services;
using System;
using System.ComponentModel;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 记录轨迹时浮在地图上方的浮条：时长、里程、当前状态。
    /// </summary>
    /// <remarks>
    /// 与轨迹面板是不同控件、不同 ViewModel：这里只读 <see cref="ITrackService"/> 的汇总属性，
    /// 不做开始/停止、也不读最近定位点（接口没有暴露，避免把平台定位类型带进共享层）。
    /// 显示与否由主页面的 ViewModel 按 <see cref="ITrackService.IsRunning"/> 开关浮条，这里只管内容。
    /// </remarks>
    public sealed class TrackingBarViewModel : MobileViewModelBase
    {
        private readonly ITrackService track;

        public TrackingBarViewModel(ITrackService track)
        {
            this.track = track ?? throw new ArgumentNullException(nameof(track));
            this.track.PropertyChanged += Track_PropertyChanged;
            this.track.RunningChanged += Track_RunningChanged;
        }

        /// <summary>
        /// 是否正在记录。
        /// </summary>
        public bool IsRunning => track.IsRunning;

        /// <summary>
        /// 已记录时长（时:分:秒）。
        /// </summary>
        public string DurationText => track.Duration.ToString("hh':'mm':'ss");

        /// <summary>
        /// 累计里程；超过 1 km 换成公里。
        /// </summary>
        public string DistanceText => track.TotalDistance > 1000
            ? $"{track.TotalDistance / 1000:0.00} km"
            : $"{track.TotalDistance:0} m";

        /// <summary>
        /// 当前状态：未记录、最近定位点的速度（m/s 与 km/h 并列），或“未知”。
        /// </summary>
        /// <remarks>
        /// 与迁移前的浮条文案一致：速度由 <see cref="ITrackService.CurrentSpeed"/> 提供（标量，
        /// 不把平台定位类型带进共享层），没有速度时显示“未知”。
        /// </remarks>
        public string StatusText => !track.IsRunning
            ? "未记录"
            : track.CurrentSpeed is { } speed ? $"{speed:0.0} m/s   {speed * 3.6:0.0} km/h" : "未知";

        private void Track_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            // 轨迹服务对具体属性名的通知口径由平台实现决定，这里不挑名字，任何变化都重算三项
            OnPropertyChanged(nameof(DurationText));
            OnPropertyChanged(nameof(DistanceText));
            OnPropertyChanged(nameof(StatusText));
        }

        private void Track_RunningChanged(object sender, EventArgs e)
        {
            OnPropertyChanged(nameof(IsRunning));
            OnPropertyChanged(nameof(DurationText));
            OnPropertyChanged(nameof(DistanceText));
            OnPropertyChanged(nameof(StatusText));
        }
    }
}
