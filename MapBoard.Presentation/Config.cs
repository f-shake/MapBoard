using CommunityToolkit.Mvvm.ComponentModel;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using Newtonsoft.Json;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Linq;

namespace MapBoard
{
    /// <summary>
    /// 桌面端的应用设置。
    /// </summary>
    /// <remarks>
    /// B9 把它从桌面端工程搬到共享层：一是为了让单测能直接构造它（测试工程不引用桌面端工程），
    /// 二是让 ViewModel 通过 <see cref="ISettingsService"/> 拿设置而不是直接摸静态单例。
    /// 命名空间仍是 <c>MapBoard</c>、属性名仍是 JSON 键名，<c>config.json</c> 的格式不变。
    /// 通知由 <see cref="ObservableObject.SetProperty{T}(ref T, T, string)"/> 显式发出，不再依赖 PropertyChanged.Fody 织入。
    /// </remarks>
    public class Config : ObservableObject, ISettingsService
    {
        public static readonly int WatermarkHeight = 72;

        private int httpTimeOut = 1000;

        private int serverLayerLoadTimeout = 5000;

        private int theme = 0;

        private List<ApiToken> apiTokens = new List<ApiToken>();

        private bool backupWhenExit = false;

        private bool backupWhenReplace = true;

        private List<BaseLayerInfo> baseLayers = new List<BaseLayerInfo>();

        private CoordinateSystem basemapCoordinateSystem = CoordinateSystem.WGS84;

        private List<double> bufferDistances = new List<double>();

        private bool enableBasemapCache = true;

        private int gpxSpeedSmoothWindow = 5;

        private bool hideWatermark = true;

        private string httpUserAgent = "Mozilla/4.0 (compatible; MSIE 8.0; Windows NT 6.1; Trident/4.0; QQWubi 133; SLCC2; .NET CLR 2.0.50727; .NET CLR 3.5.30729; .NET CLR 3.0.30729; Media Center PC 6.0; CIBA; InfoPath.2)";

        private string lastFTP = null;

        private int lastLayerListGroupType = 0;

        private Exception loadError;

        private string locationClipboardFormat = "{经度},{纬度}";

        private int maxBackupCount = 100;

        private double maxScale = 100;

        private bool remainAttribute = false;

        private bool showLocation = false;

        private bool showSideBaseLayers = true;

        private bool showSideCompass = true;

        private bool showSideLocation = true;

        private bool showSideScaleBar = true;

        private bool showSideScaleButton = false;

        private bool showSideSearch = true;

        private bool smoothScroll = true;

        private bool tapToSelect = false;

        private bool tapToSelectAllLayers = true;

        private bool thumbnailCompatibilityMode = false;

        private bool useCompactLayerList = false;

        /// <summary>
        /// 配置文件路径。由 <see cref="Load"/> 注入，<see cref="Save()"/> 用它落盘。
        /// </summary>
        private string configPath;

        /// <summary>
        /// 从指定路径加载配置（组合根在启动时调用一次）。
        /// </summary>
        /// <param name="configPath">配置文件路径。</param>
        /// <returns>加载后的配置；文件不存在或解析失败时返回默认配置。</returns>
        /// <remarks>
        /// B11.1：静态单例 <c>Instance</c> 已删除——加载只由组合根发生一次，之后经 DI 以
        /// <c>ISettingsService</c> 单例分发（与安卓端 <c>MobileConfig.Load</c> 同形）。
        /// 读文件与兜底语义保持原样：解析失败退回默认值并记 <see cref="LoadError"/>，
        /// 旧配置的暗色 <c>-1</c> 仍纠正为 2（D77）。
        /// </remarks>
        public static Config Load(string configPath)
        {
            if (string.IsNullOrEmpty(configPath))
            {
                throw new ArgumentException("配置文件路径不能为空", nameof(configPath));
            }

            Config config;
            try
            {
                if (File.Exists(configPath))
                {
                    var json = File.ReadAllText(configPath);
                    config = JsonConvert.DeserializeObject<Config>(json) ?? new Config();
                }
                else
                {
                    config = new Config();
                }
            }
            catch (Exception ex)
            {
                config = new Config();
                config.LoadError = ex;
            }

            // 旧配置把暗色记成 -1，而主题消费方只认 2；读进来就纠正（D77）。
            // 刻意放在 try 之外：将来 Theme setter 若引入会抛的校验，异常不该被上面的 catch
            // 吞成「整份配置加载失败、退回默认值」——那等于静默丢掉用户的全部设置。
            if (config.Theme == -1)
            {
                config.Theme = 2;
            }
            config.configPath = configPath;
            return config;
        }

        public event EventHandler ThemeChanged;

        /// <summary>
        /// <see cref="Extension"/>的网络服务API的Token
        /// </summary>
        public List<ApiToken> ApiTokens
        {
            get => apiTokens;
            set => SetProperty(ref apiTokens, value);
        }

        /// <summary>
        /// 退出时是否自动备份
        /// </summary>
        public bool BackupWhenExit
        {
            get => backupWhenExit;
            set => SetProperty(ref backupWhenExit, value);
        }

        /// <summary>
        /// 导入地图包以替换当前图层时是否备份
        /// </summary>
        public bool BackupWhenReplace
        {
            get => backupWhenReplace;
            set => SetProperty(ref backupWhenReplace, value);
        }

        /// <summary>
        /// 底图
        /// </summary>
        public List<BaseLayerInfo> BaseLayers
        {
            get => baseLayers;
            set => SetProperty(ref baseLayers, value);
        }

        /// <summary>
        /// 底图使用的坐标系
        /// </summary>
        public CoordinateSystem BasemapCoordinateSystem
        {
            get => basemapCoordinateSystem;
            set => SetProperty(ref basemapCoordinateSystem, value);
        }

        /// <summary>
        /// 记忆建立缓冲区的距离
        /// </summary>
        public List<double> BufferDistances
        {
            get => bufferDistances;
            set => SetProperty(ref bufferDistances, value);
        }

        /// <summary>
        /// 接口上的类型是 <see cref="IList{T}"/>，而属性类型要完全一致才算实现，
        /// 所以显式实现一份入口：存储仍是 <see cref="List{T}"/>，<c>config.json</c> 的形状不变。
        /// </summary>
        IList<double> ISettingsService.BufferDistances
        {
            get => bufferDistances;
            set => BufferDistances = value?.ToList() ?? new List<double>();
        }

        /// <summary>
        /// 启用XYZ网络瓦片底图的缓存
        /// </summary>
        public bool EnableBasemapCache
        {
            get => enableBasemapCache;
            set => SetProperty(ref enableBasemapCache, value);
        }

        /// <summary>
        /// GPX速度相关平滑的窗口大小
        /// </summary>
        public int GpxSpeedSmoothWindow
        {
            get => gpxSpeedSmoothWindow;
            set => SetProperty(ref gpxSpeedSmoothWindow, value);
        }

        /// <summary>
        /// 是否隐藏ArcGIS水印
        /// </summary>
        public bool HideWatermark
        {
            get => hideWatermark;
            set => SetProperty(ref hideWatermark, value);
        }

        /// <summary>
        /// 瓦片下载时，请求超时时间
        /// </summary>
        public int HttpTimeOut
        {
            get => httpTimeOut;
            set
            {
                if (value > 0)
                {
                    SetProperty(ref httpTimeOut, value);
                }
                else if (!EqualityComparer<int>.Default.Equals(httpTimeOut, value))
                {
                    // 非法值不写字段，但仍要发一次通知：Fody 时代它比较的是**入参**与旧值，
                    // 所以输入 0 也会发 PropertyChanged，绑定目标随即回读 1000 并回弹。
                    // 不发通知的话，双向绑定的输入框会留着用户输入的非法值（B6 定的钳制类口径，见 ClampedObservableObject）
                    OnPropertyChanged();
                }
            }
        }

        /// <summary>
        /// 默认的HTTP访问（XYZ图层）的请求头的User-Agent
        /// </summary>
        public string HttpUserAgent
        {
            get => httpUserAgent;
            set => SetProperty(ref httpUserAgent, value);
        }

        /// <summary>
        /// 记忆导出到GIS工具箱的FTP地址
        /// </summary>
        public string LastFTP
        {
            get => lastFTP;
            set => SetProperty(ref lastFTP, value);
        }

        /// <summary>
        /// 记忆所选的图层列表显示类型
        /// </summary>
        public int LastLayerListGroupType
        {
            get => lastLayerListGroupType;
            set => SetProperty(ref lastLayerListGroupType, value);
        }

        /// <summary>
        /// 加载错误信息
        /// </summary>
        public Exception LoadError
        {
            get => loadError;
            private set => SetProperty(ref loadError, value);
        }

        /// <summary>
        /// 复制位置坐标到剪贴板时，采用的格式
        /// </summary>
        public string LocationClipboardFormat
        {
            get => locationClipboardFormat;
            set => SetProperty(ref locationClipboardFormat, value);
        }

        /// <summary>
        /// 最大备份数量。超过该数量后，删除最早的备份
        /// </summary>
        public int MaxBackupCount
        {
            get => maxBackupCount;
            set => SetProperty(ref maxBackupCount, value);
        }

        /// <summary>
        /// 地图最大缩放比例尺（无UI设置）
        /// </summary>
        public double MaxScale
        {
            get => maxScale;
            set => SetProperty(ref maxScale, value);
        }

        /// <summary>
        /// 连续绘制时，是否记忆属性值
        /// </summary>
        public bool RemainAttribute
        {
            get => remainAttribute;
            set => SetProperty(ref remainAttribute, value);
        }

        /// <summary>
        /// 网路服务型图层的加载超时时间
        /// </summary>
        public int ServerLayerLoadTimeout
        {
            get => serverLayerLoadTimeout;
            set
            {
                Debug.Assert(value >= 100);
                SetProperty(ref serverLayerLoadTimeout, value);
                // 与搬家前一致：即使值没变也同步一次，避免 Parameters 与配置脱节
                Parameters.LoadTimeout = TimeSpan.FromMilliseconds(value);
            }
        }

        /// <summary>
        /// 是否显示当前位置
        /// </summary>
        public bool ShowLocation
        {
            get => showLocation;
            set => SetProperty(ref showLocation, value);
        }

        /// <summary>
        /// 侧边栏是否显示底图按钮
        /// </summary>
        public bool ShowSideBaseLayers
        {
            get => showSideBaseLayers;
            set => SetProperty(ref showSideBaseLayers, value);
        }

        /// <summary>
        /// 侧边栏是否显示指南针按钮
        /// </summary>
        public bool ShowSideCompass
        {
            get => showSideCompass;
            set => SetProperty(ref showSideCompass, value);
        }

        /// <summary>
        /// 侧边栏是否显示定位按钮
        /// </summary>
        public bool ShowSideLocation
        {
            get => showSideLocation;
            set => SetProperty(ref showSideLocation, value);
        }

        /// <summary>
        /// 侧边栏是否显示缩放条
        /// </summary>
        public bool ShowSideScaleBar
        {
            get => showSideScaleBar;
            set => SetProperty(ref showSideScaleBar, value);
        }

        /// <summary>
        /// 侧边栏是否显示放大缩小按钮
        /// </summary>
        public bool ShowSideScaleButton
        {
            get => showSideScaleButton;
            set => SetProperty(ref showSideScaleButton, value);
        }

        /// <summary>
        /// 侧边栏是否显示搜索按钮
        /// </summary>
        public bool ShowSideSearch
        {
            get => showSideSearch;
            set => SetProperty(ref showSideSearch, value);
        }

        /// <summary>
        /// 是否开启平滑滚动
        /// </summary>
        public bool SmoothScroll
        {
            get => smoothScroll;
            set => SetProperty(ref smoothScroll, value);
        }

        /// <summary>
        /// 是否单击即可选中要素
        /// </summary>
        public bool TapToSelect
        {
            get => tapToSelect;
            set => SetProperty(ref tapToSelect, value);
        }

        /// <summary>
        /// 开启单击选中要素时，是否允许选中所有图层中的要素
        /// </summary>
        public bool TapToSelectAllLayers
        {
            get => tapToSelectAllLayers;
            set => SetProperty(ref tapToSelectAllLayers, value);
        }

        /// <summary>
        /// UI主题。0=自动/默认，1=亮色，2=暗色
        /// </summary>
        public int Theme
        {
            get => theme;
            set
            {
                SetProperty(ref theme, value);
                // 与搬家前一致：即使值没变也通知一次（主题要重刷）
                ThemeChanged?.Invoke(this, EventArgs.Empty);
            }
        }

        /// <summary>
        /// 是否启用缩略图兼容模式。开启后，对于较新的格式（HEIC/AVIF）将转换为JPG后显示
        /// </summary>
        public bool ThumbnailCompatibilityMode
        {
            get => thumbnailCompatibilityMode;
            set => SetProperty(ref thumbnailCompatibilityMode, value);
        }

        /// <summary>
        /// 是否使用简约模式的图层列表
        /// </summary>
        public bool UseCompactLayerList
        {
            get => useCompactLayerList;
            set => SetProperty(ref useCompactLayerList, value);
        }

        /// <summary>
        /// 保存配置到默认文件
        /// </summary>
        public void Save()
        {
            if (string.IsNullOrEmpty(configPath))
            {
                throw new InvalidOperationException("配置路径尚未初始化：请先经 Config.Load 创建");
            }
            Save(configPath);
        }

        /// <summary>
        /// 从指定配置文件读入并覆盖当前设置（导入 .mbconfig）。
        /// </summary>
        /// <param name="path">要导入的配置文件路径。</param>
        public void LoadFrom(string path)
        {
            string json = File.ReadAllText(path);
            JsonConvert.PopulateObject(json, this);
        }

        /// <summary>
        /// 将当前配置序列化到指定文件（导出设置）
        /// </summary>
        /// <param name="savePath">目标文件路径</param>
        public void Save(string savePath)
        {
            string dir = Path.GetDirectoryName(savePath);
            if (!string.IsNullOrWhiteSpace(dir) && !Directory.Exists(dir))
            {
                Directory.CreateDirectory(dir);
            }
            File.WriteAllText(savePath, JsonConvert.SerializeObject(this, new JsonSerializerSettings() { Formatting = Formatting.Indented }));
        }
    }
}
