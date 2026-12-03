using FzLib.Programming;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using Newtonsoft.Json;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Drawing.Imaging;
using System.IO;

namespace MapBoard
{
    public class MobileConfig : INotifyPropertyChanged, IMobileSettingsService
    {
        public static readonly int WatermarkHeight = 72;

        /// <summary>
        /// 配置文件路径。由 <see cref="Load"/> 注入，Save() 用它落盘。
        /// </summary>
        private string configPath;

        private bool canRotate = false;
        private bool enableBasemapCache = true;
        private string lastCrashFile;
        private bool groupLayers;
        private double maxScale = 100;
        private bool screenAlwaysOn = false;
        public event PropertyChangedEventHandler PropertyChanged;

        /// <summary>
        /// 从配置文件加载（组合根在应用启动时调用一次，之后由容器以单例分发）。
        /// </summary>
        /// <param name="path">配置文件路径，由组合根从注入的路径集合传入。</param>
        /// <remarks>
        /// 文件不存在或解析失败时退回默认配置并写一条调试日志；B11 之前这里是静态单例的 getter，
        /// 静态访问点已经全部改成注入，所以加载只在组合根发生一次。
        /// </remarks>
        public static MobileConfig Load(string path)
        {
            if (string.IsNullOrEmpty(path))
            {
                throw new ArgumentException("配置文件路径不能为空", nameof(path));
            }

            MobileConfig config = null;
            try
            {
                if (File.Exists(path))
                {
                    var json = File.ReadAllText(path);
                    config = JsonConvert.DeserializeObject<MobileConfig>(json);
                }
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"读取配置失败，使用默认配置：{ex}");
            }

            config ??= new MobileConfig();
            // 落盘路径跟着实例走：Save() 不再依赖已删除的静态路径字段
            config.configPath = path;
            return config;
        }

        public bool AutoQuit { get; set; } = false;
        public List<BaseLayerInfo> BaseLayers { get; set; } = new List<BaseLayerInfo>();
        public bool CanRotate
        {
            get => canRotate;
            set => this.SetValueAndNotify(ref canRotate, value, nameof(CanRotate));
        }

        public bool EnableBasemapCache
        {
            get => enableBasemapCache;
            set => this.SetValueAndNotify(ref enableBasemapCache, value, nameof(EnableBasemapCache));
        }

        public string LastCrashFile
        {
            get => lastCrashFile;
            set => this.SetValueAndNotify(ref lastCrashFile, value, nameof(LastCrashFile));
        }

        public bool GroupLayers
        {
            get => groupLayers;
            set => this.SetValueAndNotify(ref groupLayers, value, nameof(GroupLayers));
        }

        public double MaxScale
        {
            get => maxScale;
            set => this.SetValueAndNotify(ref maxScale, value, nameof(MaxScale));
        }

        public bool ScreenAlwaysOn
        {
            get => screenAlwaysOn;
            set => this.SetValueAndNotify(ref screenAlwaysOn, value, nameof(ScreenAlwaysOn));
        }

        public int TrackMinDistance { get; set; } = 2;

        public int TrackMinTimeSpan { get; set; } = 2;

        public int TrackNotificationUpdateTimeSpan { get; set; } = 10;

        public bool UseReticleInDraw {  get; set; }
        public bool UseReticleInMeasure {  get; set; }

        /// <summary>
        /// 保存配置到默认文件
        /// </summary>
        public void Save()
        {
            string dir = Path.GetDirectoryName(configPath);
            if (!string.IsNullOrWhiteSpace(dir) && !Directory.Exists(dir))
            {
                Directory.CreateDirectory(dir);
            }
            File.WriteAllText(configPath, JsonConvert.SerializeObject(this, new JsonSerializerSettings() { Formatting = Formatting.Indented }));
        }
    }
}
