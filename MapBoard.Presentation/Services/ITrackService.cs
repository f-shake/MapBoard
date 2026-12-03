using MapBoard.Model;
using System;
using System.ComponentModel;
using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 轨迹记录的门面。
    /// </summary>
    /// <remarks>
    /// 安卓的轨迹记录跑在前台服务里（<c>AndroidTrackService</c>），所以真正的记录对象由平台层创建；
    /// ViewModel 只认这个门面，不再直接访问静态的“当前实例”。
    /// 门面实现由平台层在服务连接/断开时挂接与摘除，因此 <see cref="RunningChanged"/> 在所有相关时机都会触发。
    /// </remarks>
    public interface ITrackService : INotifyPropertyChanged
    {
        /// <summary>
        /// 开始/停止记录，或连接/断开平台服务时触发。
        /// </summary>
        event EventHandler RunningChanged;

        /// <summary>
        /// 一条轨迹保存完成。
        /// </summary>
        event EventHandler<GpxSavedEventArgs> GpxSaved;

        /// <summary>
        /// 记录过程中出现无法就地处理的异常（例如保存失败）。
        /// </summary>
        event EventHandler<Exception> Faulted;

        /// <summary>
        /// 当前是否正在记录。
        /// </summary>
        bool IsRunning { get; }

        /// <summary>
        /// 已记录时长。
        /// </summary>
        TimeSpan Duration { get; }

        /// <summary>
        /// 累计里程（米）。
        /// </summary>
        double TotalDistance { get; }

        /// <summary>
        /// 已记录的点数。
        /// </summary>
        int PointsCount { get; }

        /// <summary>
        /// 开始记录的时间。
        /// </summary>
        DateTime StartTime { get; }

        /// <summary>
        /// 最近一次更新的时间。
        /// </summary>
        DateTime UpdateTime { get; }

        /// <summary>
        /// 卫星状态。没有记录时为 null。
        /// </summary>
        GnssStatusInfo GnssStatus { get; }

        /// <summary>
        /// 最近一个定位点的速度（米每秒）；没有定位或未知时为 null。
        /// </summary>
        /// <remarks>
        /// 安卓的定位对象类型属于 MAUI，不放进门面，只把浮条要显示的标量暴露出来。
        /// </remarks>
        double? CurrentSpeed { get; }

        /// <summary>
        /// 最近一个定位点的快照（经纬度、海拔、精度、速度、方向）；没有定位时为 null。
        /// </summary>
        /// <remarks>
        /// 轨迹面板要显示这些值，但平台定位类型不能进共享层，所以用一个纯值类型转述。
        /// </remarks>
        TrackLocationSnapshot CurrentLocation { get; }

        /// <summary>
        /// 下次开始记录时要继续写入的轨迹文件路径。null 表示新建。
        /// </summary>
        string ResumeGpx { get; set; }

        /// <summary>
        /// 开始记录。平台层负责拉起前台服务并绑定。
        /// </summary>
        Task StartAsync();

        /// <summary>
        /// 停止记录。
        /// </summary>
        void Stop();
    }

    /// <summary>
    /// 轨迹保存完成的事件参数。
    /// </summary>
    public sealed class GpxSavedEventArgs : EventArgs
    {
        public GpxSavedEventArgs(string filePath)
        {
            FilePath = filePath;
        }

        /// <summary>
        /// 保存到的文件路径。
        /// </summary>
        public string FilePath { get; }
    }

    /// <summary>
    /// 定位点快照：平台定位类型不能进共享层，这里只转述界面要显示的值。
    /// </summary>
    public sealed class TrackLocationSnapshot
    {
        /// <summary>纬度（WGS84）。</summary>
        public double Latitude { get; init; }

        /// <summary>经度（WGS84）。</summary>
        public double Longitude { get; init; }

        /// <summary>海拔（米），未知为 null。</summary>
        public double? Altitude { get; init; }

        /// <summary>水平精度（米），未知为 null。</summary>
        public double? Accuracy { get; init; }

        /// <summary>速度（米每秒），未知为 null。</summary>
        public double? Speed { get; init; }

        /// <summary>方向（度），未知为 null。</summary>
        public double? Course { get; init; }
    }
}
