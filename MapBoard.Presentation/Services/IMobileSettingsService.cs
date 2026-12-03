using MapBoard.Model;
using System.Collections.Generic;
using System.ComponentModel;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 安卓端的设置读写入口。
    /// </summary>
    /// <remarks>
    /// 不复用桌面的 <see cref="ISettingsService"/>：那边是桌面设置页的全集（四十多个成员），
    /// 安卓的配置文件只有十几项，强行实现会造出一堆没人用的假成员。
    /// 属性名与移动端配置文件的 JSON 键名一一对应，改名等于改文件格式。
    /// 实现者是安卓的 <c>MobileConfig</c>（它原本就实现 <see cref="INotifyPropertyChanged"/>）。
    /// </remarks>
    public interface IMobileSettingsService : INotifyPropertyChanged
    {
        /// <summary>
        /// 是否在切到后台一段时间后自动退出。
        /// </summary>
        bool AutoQuit { get; set; }

        /// <summary>
        /// 底图集合。
        /// </summary>
        List<BaseLayerInfo> BaseLayers { get; set; }

        /// <summary>
        /// 是否允许地图旋转。
        /// </summary>
        bool CanRotate { get; set; }

        /// <summary>
        /// 是否启用底图瓦片缓存。
        /// </summary>
        bool EnableBasemapCache { get; set; }

        /// <summary>
        /// 是否按分组显示图层面板。
        /// </summary>
        bool GroupLayers { get; set; }

        /// <summary>
        /// 上一次已提示过的崩溃日志文件路径。用于避免同一个崩溃反复弹窗。
        /// </summary>
        string LastCrashFile { get; set; }

        /// <summary>
        /// 地图允许的最大比例尺。
        /// </summary>
        double MaxScale { get; set; }

        /// <summary>
        /// 是否保持屏幕常亮。
        /// </summary>
        bool ScreenAlwaysOn { get; set; }

        /// <summary>
        /// 轨迹记录的最小距离间隔（米）。
        /// </summary>
        int TrackMinDistance { get; set; }

        /// <summary>
        /// 轨迹记录的最小时间间隔（秒）。
        /// </summary>
        int TrackMinTimeSpan { get; set; }

        /// <summary>
        /// 轨迹通知的刷新间隔（秒）。
        /// </summary>
        int TrackNotificationUpdateTimeSpan { get; set; }

        /// <summary>
        /// 绘制时是否使用准星。
        /// </summary>
        bool UseReticleInDraw { get; set; }

        /// <summary>
        /// 测量时是否使用准星。
        /// </summary>
        bool UseReticleInMeasure { get; set; }

        /// <summary>
        /// 立即把设置落盘。
        /// </summary>
        void Save();
    }
}
