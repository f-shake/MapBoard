using MapBoard.Model;
using System;
using System.Collections.Generic;
using System.ComponentModel;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 设置的读写入口。ViewModel 不直接碰静态设置单例，否则单测里没法替换。
    /// </summary>
    /// <remarks>
    /// 成员按「B9 真的用到了」逐个加：桌面端的设置页把 <c>Config</c> 的二十多个属性直接绑在界面上，
    /// 主窗口/侧栏/图层面板也各有几处，所以这里的表面基本等于设置项目的全集。
    /// 实现者是 <c>MapBoard.Config</c> 本身（它继承 <c>ObservableObject</c>），没有包装类——
    /// 设置只有一个通知源，界面绑定的也是同一个对象。
    /// </remarks>
    public interface ISettingsService : INotifyPropertyChanged
    {
        /// <summary>
        /// 缓冲区分析的历史距离（升序，单位与当前坐标系一致）。
        /// </summary>
        IList<double> BufferDistances { get; set; }

        /// <summary>
        /// 扩展的网络服务 API Token（设置页要列出来让用户填）。
        /// </summary>
        List<ApiToken> ApiTokens { get; set; }

        /// <summary>
        /// 列表是否使用平滑滚动。
        /// </summary>
        bool SmoothScroll { get; set; }

        /// <summary>
        /// 图片缩略图是否使用兼容模式（先把图片转成可显示的临时文件）。
        /// </summary>
        bool ThumbnailCompatibilityMode { get; set; }

        /// <summary>
        /// 是否显示设备位置。
        /// </summary>
        bool ShowLocation { get; set; }

        /// <summary>
        /// 侧边栏是否显示指南针。
        /// </summary>
        bool ShowSideCompass { get; set; }

        /// <summary>
        /// 侧边栏是否显示底图按钮。
        /// </summary>
        bool ShowSideBaseLayers { get; set; }

        /// <summary>
        /// 侧边栏是否显示定位按钮。
        /// </summary>
        bool ShowSideLocation { get; set; }

        /// <summary>
        /// 侧边栏是否显示缩放条。
        /// </summary>
        bool ShowSideScaleBar { get; set; }

        /// <summary>
        /// 侧边栏是否显示放大缩小按钮。
        /// </summary>
        bool ShowSideScaleButton { get; set; }

        /// <summary>
        /// 侧边栏是否显示搜索按钮。
        /// </summary>
        bool ShowSideSearch { get; set; }

        /// <summary>
        /// 图层列表是否使用简约模式。
        /// </summary>
        bool UseCompactLayerList { get; set; }

        /// <summary>
        /// 记忆的图层列表分组方式（0 顺序 / 1 组别 / 2 类型）。
        /// </summary>
        int LastLayerListGroupType { get; set; }

        /// <summary>
        /// 地图允许的最大比例尺。侧栏算缩放层级要用。
        /// </summary>
        double MaxScale { get; set; }

        /// <summary>
        /// 是否隐藏 ArcGIS 水印。
        /// </summary>
        bool HideWatermark { get; set; }

        /// <summary>
        /// 是否启用底图瓦片缓存。
        /// </summary>
        bool EnableBasemapCache { get; set; }

        /// <summary>
        /// 底图集合。
        /// </summary>
        List<BaseLayerInfo> BaseLayers { get; set; }

        /// <summary>
        /// 底图使用的坐标系。
        /// </summary>
        CoordinateSystem BasemapCoordinateSystem { get; set; }

        /// <summary>
        /// 退出时是否自动备份。
        /// </summary>
        bool BackupWhenExit { get; set; }

        /// <summary>
        /// 导入地图包以替换当前图层时是否备份。
        /// </summary>
        bool BackupWhenReplace { get; set; }

        /// <summary>
        /// 保留的备份份数上限。
        /// </summary>
        int MaxBackupCount { get; set; }

        /// <summary>
        /// 连续绘制时是否记忆属性值。
        /// </summary>
        bool RemainAttribute { get; set; }

        /// <summary>
        /// 是否单击即选中要素。
        /// </summary>
        bool TapToSelect { get; set; }

        /// <summary>
        /// 单击选中要素时是否允许选中所有图层的要素。
        /// </summary>
        bool TapToSelectAllLayers { get; set; }

        /// <summary>
        /// 网路服务型图层的加载超时时间（毫秒）。
        /// </summary>
        int ServerLayerLoadTimeout { get; set; }

        /// <summary>
        /// HTTP 访问（XYZ 图层、扩展接口）的超时时间（毫秒）。
        /// </summary>
        int HttpTimeOut { get; set; }

        /// <summary>
        /// HTTP 访问使用的 User-Agent。
        /// </summary>
        string HttpUserAgent { get; set; }

        /// <summary>
        /// 复制位置坐标到剪贴板时采用的格式。
        /// </summary>
        string LocationClipboardFormat { get; set; }

        /// <summary>
        /// 记忆的 FTP 地址（导出到 GIS 工具箱时用）。
        /// </summary>
        string LastFTP { get; set; }

        /// <summary>
        /// GPX 速度平滑的窗口大小。
        /// </summary>
        int GpxSpeedSmoothWindow { get; set; }

        /// <summary>
        /// UI 主题：0 自动 / 1 亮色 / 2 暗色。旧配置里的 <c>-1</c> 仍按暗色兼容。
        /// </summary>
        int Theme { get; set; }

        /// <summary>
        /// 主题变化。即使设置成同值也会触发一次（主题需要重刷），不能只看 <see cref="INotifyPropertyChanged"/>。
        /// </summary>
        event EventHandler ThemeChanged;

        /// <summary>
        /// 最近一次加载配置的异常；null 表示正常。
        /// </summary>
        Exception LoadError { get; }

        /// <summary>
        /// 立即把设置落盘。
        /// </summary>
        void Save();

        /// <summary>
        /// 把当前设置写到指定路径（导出 .mbconfig）。
        /// </summary>
        void Save(string path);

        /// <summary>
        /// 从指定配置文件读入并覆盖当前设置（导入 .mbconfig）。
        /// </summary>
        void LoadFrom(string path);
    }
}
