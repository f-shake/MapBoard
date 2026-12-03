using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Linq;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 设置服务的假实现：只记录被写入的值，不碰磁盘。
    /// </summary>
    /// <remarks>
    /// 属性都是普通自动属性；需要模拟「设置变了」时由用例自己调 <see cref="RaisePropertyChanged"/>，
    /// 这样假实现不必为每个属性写一遍 <c>SetProperty</c>，也不会因为接口加成员就大面积改动用例。
    /// </remarks>
    public sealed class FakeSettingsService : ISettingsService
    {
        public event PropertyChangedEventHandler PropertyChanged;

        public List<ApiToken> ApiTokens { get; set; } = new List<ApiToken>();

        public IList<double> BufferDistances { get; set; } = new List<double>();

        public bool SmoothScroll { get; set; } = true;

        public bool ThumbnailCompatibilityMode { get; set; }

        public bool ShowLocation { get; set; }

        public bool ShowSideCompass { get; set; } = true;

        public bool ShowSideBaseLayers { get; set; } = true;

        public bool ShowSideLocation { get; set; } = true;

        public bool ShowSideScaleBar { get; set; } = true;

        public bool ShowSideScaleButton { get; set; }

        public bool ShowSideSearch { get; set; } = true;

        public bool UseCompactLayerList { get; set; }

        public int LastLayerListGroupType { get; set; }

        public double MaxScale { get; set; } = 100;

        public bool HideWatermark { get; set; } = true;

        public bool EnableBasemapCache { get; set; } = true;

        public List<BaseLayerInfo> BaseLayers { get; set; } = new List<BaseLayerInfo>();

        public CoordinateSystem BasemapCoordinateSystem { get; set; } = CoordinateSystem.WGS84;

        public bool BackupWhenExit { get; set; }

        public bool BackupWhenReplace { get; set; } = true;

        public int MaxBackupCount { get; set; } = 100;

        public bool RemainAttribute { get; set; }

        public bool TapToSelect { get; set; }

        public bool TapToSelectAllLayers { get; set; } = true;

        public int ServerLayerLoadTimeout { get; set; } = 5000;

        public int HttpTimeOut { get; set; } = 1000;

        public string HttpUserAgent { get; set; } = "MapBoard.Tests";

        public string LocationClipboardFormat { get; set; } = "{经度},{纬度}";

        public string LastFTP { get; set; }

        public int GpxSpeedSmoothWindow { get; set; } = 5;

        public int Theme { get; set; }

        public int SaveCount { get; private set; }

        /// <summary>
        /// 最近一次导入的配置文件路径（B11.1 起 ISettingsService 提供导入/导出）。
        /// </summary>
        public string LastLoadedFrom { get; private set; }

        /// <summary>
        /// 最近一次导出到的配置文件路径。
        /// </summary>
        public string LastSavedTo { get; private set; }

        public Exception LoadError { get; set; }

        public event EventHandler ThemeChanged;

        public void Save()
        {
            SaveCount++;
        }

        public void Save(string path)
        {
            LastSavedTo = path;
        }

        public void LoadFrom(string path)
        {
            LastLoadedFrom = path;
        }

        /// <summary>
        /// 模拟主题变化（`Config` 的同值重刷语义只能用事件模拟）。
        /// </summary>
        public void RaiseThemeChanged()
        {
            ThemeChanged?.Invoke(this, EventArgs.Empty);
        }

        public double[] CurrentBufferDistances => BufferDistances?.ToArray() ?? Array.Empty<double>();

        /// <summary>
        /// 模拟「设置被改了」。用例想验证绑定跟着更新时用它。
        /// </summary>
        public void RaisePropertyChanged(string propertyName)
        {
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
        }
    }

    /// <summary>
    /// 日志的假实现：收集起来供断言。
    /// </summary>
    public sealed class FakeLogger : ILoggerAdapter
    {
        public List<string> Infos { get; } = new List<string>();

        public List<(string Message, Exception Exception)> Errors { get; } = new List<(string, Exception)>();

        public void Info(string message)
        {
            Infos.Add(message);
        }

        public void Error(string message, Exception exception = null)
        {
            Errors.Add((message, exception));
        }
    }
}
