using FzLib.Programming;
using MapBoard.IO;
using MapBoard.Model;
using MapBoard.Models;
using Newtonsoft.Json;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Drawing.Imaging;
using System.IO;

namespace MapBoard
{
    public class MobileConfig : INotifyPropertyChanged
    {
        public static readonly int WatermarkHeight = 72;
        private static readonly string path = FolderPaths.ConfigPath;
        private static MobileConfig instance;
        private bool canRotate = false;
        private bool enableBasemapCache = true;
        private string lastCrashFile;
        private bool groupLayers;
        private double maxScale = 100;
        private bool screenAlwaysOn = false;
        public event PropertyChangedEventHandler PropertyChanged;

        /// <summary>
        /// 配置类单例
        /// </summary>
        public static MobileConfig Instance
        {
            get
            {
                if (instance == null)
                {
                    try
                    {
                        if (File.Exists(path))
                        {
                            var json = File.ReadAllText(path);
                            instance = JsonConvert.DeserializeObject<MobileConfig>(json);
                        }
                        else
                        {
                            instance = new MobileConfig();
                        }
                    }
                    catch (Exception ex)
                    {
                        instance = new MobileConfig();
                    }
                }
                return instance;
            }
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
            string dir = Path.GetDirectoryName(path);
            if (!string.IsNullOrWhiteSpace(dir) && !Directory.Exists(dir))
            {
                Directory.CreateDirectory(Path.GetDirectoryName(path));
            }
            File.WriteAllText(path, JsonConvert.SerializeObject(this, new JsonSerializerSettings() { Formatting = Formatting.Indented }));
        }
    }
}
