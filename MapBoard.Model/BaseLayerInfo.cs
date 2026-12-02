using CommunityToolkit.Mvvm.ComponentModel;
using Newtonsoft.Json;
using System;

namespace MapBoard.Model
{
    /// <summary>
    /// 底图图层
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody，改由 <see cref="ObservableObject.SetProperty{T}"/> 显式通知。
    /// </remarks>
    public class BaseLayerInfo : ObservableObject, ICloneable
    {
        private double brightness = 0;
        private string colorRampParameters;
        private double contrast = 0;
        private bool enable = true;
        private double gamma;
        private string host;
        private int index;
        private int maxLevel = -1;
        private int minLevel = -1;
        private string name;
        private double opacity = 1;
        private string origin;
        private string otherHeaders;
        private string path;
        private string referer;
        private string renderer;
        private string stretchParameters;
        private BaseLayerType type;
        private string userAgent;
        private bool visible = true;

        public BaseLayerInfo()
        {
        }

        public BaseLayerInfo(BaseLayerType type, string path)
        {
            Name = "未命名";
            Type = type;
            Path = path ?? throw new ArgumentNullException(nameof(path));
        }

        /// <summary>
        /// 亮度值（-100~100）
        /// </summary>
        public double Brightness
        {
            get => brightness;
            set => SetProperty(ref brightness, value);
        }

        /// <summary>
        /// 拉伸颜色参数
        /// </summary>
        public string ColorRampParameters
        {
            get => colorRampParameters;
            set => SetProperty(ref colorRampParameters, value);
        }

        /// <summary>
        /// 对比度（-100~100）
        /// </summary>
        public double Contrast
        {
            get => contrast;
            set => SetProperty(ref contrast, value);
        }

        /// <summary>
        /// 是否加载图层
        /// </summary>
        public bool Enable
        {
            get => enable;
            set => SetProperty(ref enable, value);
        }

        /// <summary>
        /// 伽马曲线（-100~100）
        /// </summary>
        public double Gamma
        {
            get => gamma;
            set => SetProperty(ref gamma, value);
        }

        /// <summary>
        /// HTTP请求头Host
        /// </summary>
        public string Host
        {
            get => host;
            set => SetProperty(ref host, value);
        }

        /// <summary>
        /// 用于在UI中显示的顺序号
        /// </summary>
        [JsonIgnore]
        public int Index
        {
            get => index;
            set => SetProperty(ref index, value);
        }

        /// <summary>
        /// 最大缩放比例
        /// </summary>
        public int MaxLevel
        {
            get => maxLevel;
            set => SetProperty(ref maxLevel, value);
        }

        /// <summary>
        /// 最小缩放比例
        /// </summary>
        public int MinLevel
        {
            get => minLevel;
            set => SetProperty(ref minLevel, value);
        }

        /// <summary>
        /// 图层名
        /// </summary>
        public string Name
        {
            get => name;
            set => SetProperty(ref name, value);
        }

        /// <summary>
        /// 不透明度
        /// </summary>
        public double Opacity
        {
            get => opacity;
            set => SetProperty(ref opacity, value);
        }

        /// <summary>
        /// HTTP请求头Origin
        /// </summary>
        public string Origin
        {
            get => origin;
            set => SetProperty(ref origin, value);
        }

        /// <summary>
        /// HTTP请求头中其他属性（无用）
        /// </summary>
        public string OtherHeaders
        {
            get => otherHeaders;
            set => SetProperty(ref otherHeaders, value);
        }

        /// <summary>
        /// 底图的路径，若是瓦片图则是Url，若是其它则是文件地址
        /// </summary>
        public string Path
        {
            get => path;
            set => SetProperty(ref path, value);
        }

        /// <summary>
        /// HTTP请求头Referer
        /// </summary>
        public string Referer
        {
            get => referer;
            set => SetProperty(ref referer, value);
        }

        /// <summary>
        /// 渲染器
        /// </summary>
        public string Renderer
        {
            get => renderer;
            set => SetProperty(ref renderer, value);
        }

        /// <summary>
        /// 拉伸参数
        /// </summary>
        public string StretchParameters
        {
            get => stretchParameters;
            set => SetProperty(ref stretchParameters, value);
        }

        /// <summary>
        /// 用于识别ArcGIS中图层的ID
        /// </summary>
        [JsonIgnore]
        public Guid TempID { get; } = Guid.NewGuid();

        /// <summary>
        /// 底图的类型
        /// </summary>
        public BaseLayerType Type
        {
            get => type;
            set => SetProperty(ref type, value);
        }

        /// <summary>
        /// HTTP请求头User-Agent
        /// </summary>
        public string UserAgent
        {
            get => userAgent;
            set => SetProperty(ref userAgent, value);
        }

        /// <summary>
        /// 是否显示图层
        /// </summary>
        public bool Visible
        {
            get => visible;
            set => SetProperty(ref visible, value);
        }

        public BaseLayerInfo Clone()
        {
            return MemberwiseClone() as BaseLayerInfo;
        }

        object ICloneable.Clone()
        {
            return MemberwiseClone();
        }
    }
}
