using CommunityToolkit.Mvvm.ComponentModel;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 建立缓冲区对话框的 ViewModel。
    /// </summary>
    /// <remarks>
    /// 与迁移前的 code-behind 逐项等价，唯一的行为变化是：校验没通过时不再把距离写进配置（B6 决策 D6）。
    /// </remarks>
    public class BufferViewModel : ViewModelBase
    {
        private readonly ISettingsService settings;
        private IMapLayerInfo targetLayer;
        private bool toNewLayer = false;
        private bool union = true;
        private ObservableCollection<ValueTypeWrapper<double>> distanceWrappers;

        public BufferViewModel(MapLayerCollection layers, ISettingsService settings)
        {
            this.settings = settings;
            PolygonLayers = layers
                .EditableLayers
                .Where(p => p.GeometryType is GeometryType.Polygon)
                .Cast<IMapLayerInfo>()
                .ToList();
            distanceWrappers = new ObservableCollection<ValueTypeWrapper<double>>(
                settings.BufferDistances.Select(p => new ValueTypeWrapper<double>(p)));
        }

        /// <summary>
        /// 计算出来的各圈距离，验证通过后才有值。
        /// </summary>
        public double[] Distances { get; private set; }

        /// <summary>
        /// 距离值。为了能双向绑定，值类型要用引用类型包一层。
        /// </summary>
        public ObservableCollection<ValueTypeWrapper<double>> DistanceWrappers
        {
            get => distanceWrappers;
            set => SetProperty(ref distanceWrappers, value);
        }

        /// <summary>
        /// 所有多边形图层。
        /// </summary>
        public List<IMapLayerInfo> PolygonLayers { get; }

        /// <summary>
        /// 目标图层。
        /// </summary>
        public IMapLayerInfo TargetLayer
        {
            get => targetLayer;
            set => SetProperty(ref targetLayer, value);
        }

        /// <summary>
        /// 是否生成到新图层。
        /// </summary>
        public bool ToNewLayer
        {
            get => toNewLayer;
            set => SetProperty(ref toNewLayer, value);
        }

        /// <summary>
        /// 是否合并成单个图形。
        /// </summary>
        public bool Union
        {
            get => union;
            set => SetProperty(ref union, value);
        }

        /// <summary>
        /// 单击“增加距离”时追加一个空行。
        /// </summary>
        public void AddEmptyDistance()
        {
            DistanceWrappers.Add(new ValueTypeWrapper<double>(double.NaN));
        }

        public override bool Validate()
        {
            var distances = DistanceWrappers
                .Where(p => !double.IsNaN(p.Value))
                .Select(p => p.Value)
                .OrderBy(p => p)
                .ToList();
            if (distances.Count == 0 || distances.Any(p => p <= 0))
            {
                SetError("距离超出范围");
                return false;
            }
            if (Enumerable.Range(0, distances.Count - 1).Any(i => distances[i] == distances[i + 1]))
            {
                SetError("存在相邻相同的距离");
                return false;
            }
            if (ToNewLayer == false && TargetLayer == null)
            {
                SetError("未指定目标图层");
                return false;
            }
            ClearError();
            DistanceWrappers = new ObservableCollection<ValueTypeWrapper<double>>(
                distances.Select(p => new ValueTypeWrapper<double>(p)));
            settings.BufferDistances = distances;
            Distances = distances.ToArray();
            return true;
        }
    }
}
