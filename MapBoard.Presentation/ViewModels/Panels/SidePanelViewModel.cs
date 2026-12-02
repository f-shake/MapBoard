using MapBoard.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.Util;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;

namespace MapBoard.Presentation.ViewModels.Panels
{
    /// <summary>
    /// 地图侧栏的状态：右下角坐标/比例尺/层级、缩放滑块、定位面板。
    /// </summary>
    /// <remarks>
    /// 视图只负责“从地图取读数”和“把请求执行到地图上”：
    /// <list type="bullet">
    /// <item>活动的地图读数（鼠标位置、比例尺、每像素长度）由视图采样后交给 <see cref="UpdateScale"/>，这里纯计算；</item>
    /// <item>缩放滑块与定位模式是这里的属性，用户改动时分别抛 <see cref="ScaleRequested"/> 与 <see cref="AutoPanModeRequested"/>，由视图去调地图。</item>
    /// </list>
    /// 这里不引用任何平台地图控件的类型，也不引用 <c>Esri.ArcGISRuntime.Location</c>——
    /// 定位读数由视图整理成字符串/键值对后经 <see cref="ApplyLocationStatus"/> 与
    /// <see cref="ApplyLocationProperties"/> 传进来。
    /// </remarks>
    public class SidePanelViewModel : ViewModelBase
    {
        private readonly ISettingsService settingsService;

        private readonly ILoggerAdapter logger;

        private string latitude;

        private string longitude;

        private string scale;

        private string scaleBarLength;

        private string scaleLevel;

        private double mapScalePercent;

        private int panMode;

        private string locationStatus;

        /// <summary>
        /// 最近一次鼠标位置的纬度。视角变化（没有新的鼠标位置）时比例尺条长度仍按它算，与迁移前一致。
        /// </summary>
        private double? lastLatitude;

        /// <summary>
        /// 构造 ViewModel。
        /// </summary>
        /// <param name="settings">设置（要读 <see cref="ISettingsService.MaxScale"/>）。</param>
        /// <param name="logger">可选的日志出口，只用于记录非法输入。</param>
        public SidePanelViewModel(ISettingsService settings, ILoggerAdapter logger = null)
        {
            settingsService = settings ?? throw new ArgumentNullException(nameof(settings));
            this.logger = logger;
        }

        /// <summary>
        /// 用户拖动缩放条时请求地图缩放。视图订阅后用 <c>SetViewpointScaleAsync</c> 执行。
        /// </summary>
        public event EventHandler<ScaleRequestedEventArgs> ScaleRequested;

        /// <summary>
        /// 用户切换定位的罗盘模式时请求写回 <c>LocationDisplay.AutoPanMode</c>。
        /// </summary>
        public event EventHandler<int> AutoPanModeRequested;

        /// <summary>
        /// 鼠标位置纬度（已格式化）。随 <see cref="UpdateScale"/> 更新。
        /// </summary>
        public string Latitude
        {
            get => latitude;
            private set => SetProperty(ref latitude, value);
        }

        /// <summary>
        /// 鼠标位置经度（已格式化）。随 <see cref="UpdateScale"/> 更新。
        /// </summary>
        public string Longitude
        {
            get => longitude;
            private set => SetProperty(ref longitude, value);
        }

        /// <summary>
        /// 比例尺（<c>1:?</c> 的数字部分）。
        /// </summary>
        public string Scale
        {
            get => scale;
            private set => SetProperty(ref scale, value);
        }

        /// <summary>
        /// 比例尺条代表的真实长度，如 <c>12.34m</c>。
        /// </summary>
        public string ScaleBarLength
        {
            get => scaleBarLength;
            private set => SetProperty(ref scaleBarLength, value);
        }

        /// <summary>
        /// 缩放层级的显示文本，如 <c>85%</c>。
        /// </summary>
        public string ScaleLevel
        {
            get => scaleLevel;
            private set => SetProperty(ref scaleLevel, value);
        }

        /// <summary>
        /// 缩放条的位置（0~100）。用户拖动时由绑定写入，随后抛 <see cref="ScaleRequested"/>。
        /// </summary>
        public double MapScalePercent
        {
            get => mapScalePercent;
            set
            {
                // D47：校验的是入参 value，不是后备字段。NaN 无法给出目标比例尺，直接忽略
                if (double.IsNaN(value))
                {
                    logger?.Info("侧栏缩放百分比收到 NaN，已忽略");
                    return;
                }

                // 钳到 0~100 后再算目标比例尺；Math.Clamp(NaN) 仍为 NaN，所以上面必须先挡掉
                double clamped = Math.Clamp(value, MapScaleCalculator.MinLevel, MapScaleCalculator.MaxLevel);

                // 与迁移前的 Fody 保持一致：比较入参而不是钳制后的值，否则越界写入后界面不会回弹
                bool changed = !mapScalePercent.Equals(value);
                mapScalePercent = clamped;
                if (changed)
                {
                    OnPropertyChanged(nameof(MapScalePercent));
                }

                ScaleRequested?.Invoke(
                    this,
                    new ScaleRequestedEventArgs(MapScaleCalculator.ComputeTargetScale(clamped, settingsService.MaxScale)));
            }
        }

        /// <summary>
        /// 定位的罗盘模式（0 关闭 / 1 居中 / 2 导航 / 3 指南针），对应 <c>LocationDisplayAutoPanMode</c>。
        /// </summary>
        public int PanMode
        {
            get => panMode;
            set
            {
                if (SetProperty(ref panMode, value))
                {
                    AutoPanModeRequested?.Invoke(this, value);
                }
            }
        }

        /// <summary>
        /// 定位数据源的状态文本（已停止 / 正在定位 / 已定位 / 正在停止 / 定位失败）。
        /// </summary>
        public string LocationStatus
        {
            get => locationStatus;
            private set => SetProperty(ref locationStatus, value);
        }

        /// <summary>
        /// 定位面板里逐行显示的位置属性。由 <see cref="ApplyLocationProperties"/> 增量维护。
        /// </summary>
        public ObservableCollection<PropertyNameValue> LocationProperties { get; } = new ObservableCollection<PropertyNameValue>();

        /// <summary>
        /// 由视图在地图鼠标移动或视角变化时调用：写入坐标/比例尺/层级，并在缩放条未被悬停时把层级回写给缩放条。
        /// </summary>
        /// <param name="inputs">视图采样到的地图读数。</param>
        public void UpdateScale(MapScaleInputs inputs)
        {
            if (inputs.Latitude.HasValue && inputs.Longitude.HasValue)
            {
                lastLatitude = inputs.Latitude.Value;
                Latitude = inputs.Latitude.Value.ToString("0.000000");
                Longitude = inputs.Longitude.Value.ToString("0.000000");
            }

            MapScaleTextInfo info = MapScaleCalculator.Compute(
                inputs.MapScale,
                settingsService.MaxScale,
                inputs.UnitsPerPixel,
                inputs.PanelWidth,
                lastLatitude);

            Scale = info.Scale;
            ScaleBarLength = info.ScaleBarLength;
            ScaleLevel = info.LevelText;

            // 只在缩放条没有被鼠标压住时回写：拖动过程中由用户决定位置，不能被视角变化打断。
            // 这里直接写后备字段：走 setter 会再抛一次 ScaleRequested，等于自己触发一次地图缩放。
            if (!inputs.IsScaleSliderHovered)
            {
                SetProperty(ref mapScalePercent, info.Level, nameof(MapScalePercent));
            }
        }

        /// <summary>
        /// 写入定位状态文本。
        /// </summary>
        public void ApplyLocationStatus(string status)
        {
            LocationStatus = status;
        }

        /// <summary>
        /// 增量合并定位属性：同名更新、多余删除、顺序保持（迁移前的语义）。
        /// </summary>
        /// <param name="items">视图整理好的“名称-值”列表。</param>
        public void ApplyLocationProperties(IReadOnlyList<(string Name, string Value)> items)
        {
            if (items == null)
            {
                return;
            }

            foreach (var item in items)
            {
                PropertyNameValue existing = LocationProperties.FirstOrDefault(p => p.Name == item.Name);
                if (existing == null)
                {
                    LocationProperties.Add(new PropertyNameValue(item.Name, item.Value));
                }
                else
                {
                    existing.Value = item.Value;
                }
            }

            // 反向遍历删除：正序删会打乱下标
            for (int i = LocationProperties.Count - 1; i >= 0; i--)
            {
                string name = LocationProperties[i].Name;
                if (!items.Any(p => p.Name == name))
                {
                    LocationProperties.RemoveAt(i);
                }
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }

    /// <summary>
    /// 视图交给 <see cref="SidePanelViewModel.UpdateScale"/> 的一次地图读数。
    /// </summary>
    /// <param name="MapScale">地图当前比例尺（1:?）。</param>
    /// <param name="UnitsPerPixel">地图上每像素代表的地面长度（米）。</param>
    /// <param name="PanelWidth">比例尺条所在的像素宽度（视图的 <c>ActualWidth</c>）。</param>
    /// <param name="Latitude">鼠标位置的纬度（度）；视角变化、没有新鼠标位置时为 null。</param>
    /// <param name="Longitude">鼠标位置的经度（度）；与 <paramref name="Latitude"/> 成对出现。</param>
    /// <param name="IsScaleSliderHovered">缩放条当前是否被鼠标悬停（命中测试留在视图）。</param>
    public readonly record struct MapScaleInputs(
        double MapScale,
        double UnitsPerPixel,
        double PanelWidth,
        double? Latitude,
        double? Longitude,
        bool IsScaleSliderHovered);

    /// <summary>
    /// 缩放请求：视图拿到 <see cref="TargetScale"/> 后调用 <c>SetViewpointScaleAsync</c>。
    /// </summary>
    public sealed class ScaleRequestedEventArgs : EventArgs
    {
        /// <summary>
        /// 构造缩放请求。
        /// </summary>
        /// <param name="targetScale">目标比例尺（1:?）。</param>
        public ScaleRequestedEventArgs(double targetScale)
        {
            TargetScale = targetScale;
        }

        /// <summary>
        /// 目标比例尺（1:?）。
        /// </summary>
        public double TargetScale { get; }
    }
}
