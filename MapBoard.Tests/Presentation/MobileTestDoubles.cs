using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Mapping;
using MapBoard.IO.Formats.Gps;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B11 移动端 ViewModel 测试用的纯内存图层。
    /// </summary>
    /// <remarks>
    /// 真实的 <see cref="IMapLayerInfo"/> 需要 Esri 移动地理数据库，单测里造不出来；
    /// 这里只实现 ViewModel 用到的属性与回调，地图相关成员返回空值。
    /// <see cref="Clone"/> 刻意做成深拷贝（与 <c>MapLayerInfo</c>/<c>MgdbMapLayerInfo</c> 的 Adapt 语义一致），
    /// 否则 <see cref="LayerStyleViewModel"/> 的“编辑副本不写回原图层”契约会被假实现的浅拷贝掩盖。
    /// </remarks>
    internal sealed class MobileFakeLayer : LayerInfo, IMapLayerInfo
    {
        /// <summary>
        /// 为 true 时 <see cref="Clone"/> 返回一个不是图层对象的实例，用来验证 ViewModel 的克隆失败分支。
        /// </summary>
        public bool BreakClone { get; set; }

        public event EventHandler<FeaturesChangedEventArgs> FeaturesChanged;

        public event EventHandler Unattached;

        public bool CanEdit => true;

        public global::Esri.ArcGISRuntime.Geometry.GeometryType GeometryType
            => global::Esri.ArcGISRuntime.Geometry.GeometryType.Point;

        public ObservableCollection<FeaturesChangedEventArgs> Histories { get; } = new ObservableCollection<FeaturesChangedEventArgs>();

        public bool IsLoaded => true;

        public FeatureLayer Layer => null;

        public long NumberOfFeatures => 0;

        public Task AddFeatureAsync(Feature feature, FeaturesChangedSource source) => Task.CompletedTask;

        public Task AddFeatureAsync(Feature feature, FeaturesChangedSource source, bool rebuildFeatures) => Task.CompletedTask;

        public Task<IEnumerable<Feature>> AddFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source)
            => Task.FromResult<IEnumerable<Feature>>(Array.Empty<Feature>());

        public Task<IEnumerable<Feature>> AddFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source, bool rebuildFeatures)
            => Task.FromResult<IEnumerable<Feature>>(Array.Empty<Feature>());

        public Feature CreateFeature() => null;

        public Feature CreateFeature(IEnumerable<KeyValuePair<string, object>> attributes, global::Esri.ArcGISRuntime.Geometry.Geometry geometry) => null;

        public Task DeleteFeatureAsync(Feature feature, FeaturesChangedSource source) => Task.CompletedTask;

        public Task DeleteFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source) => Task.CompletedTask;

        public SymbolInfo GetDefaultSymbol() => SymbolInfo.DefaultPointSymbol;

        public Layer GetLayerForLayerList() => null;

        public Task LoadAsync() => Task.CompletedTask;

        public Task<global::Esri.ArcGISRuntime.Geometry.Envelope> QueryExtentAsync(QueryParameters parameters)
            => Task.FromResult<global::Esri.ArcGISRuntime.Geometry.Envelope>(null);

        public Task<FeatureQueryResult> QueryFeaturesAsync(QueryParameters parameters) => Task.FromResult<FeatureQueryResult>(null);

        public Task ReloadAsync(MapLayerCollection layers) => Task.CompletedTask;

        public Task UpdateFeatureAsync(UpdatedFeature feature, FeaturesChangedSource source) => Task.CompletedTask;

        public Task UpdateFeaturesAsync(IEnumerable<UpdatedFeature> features, FeaturesChangedSource source) => Task.CompletedTask;

        public Task DeleteAsync() => Task.CompletedTask;

        public void Dispose()
        {
        }

        /// <summary>
        /// 深拷贝：把设置类属性都换成新实例，模拟真实图层的克隆语义。
        /// </summary>
        public override object Clone()
        {
            if (BreakClone)
            {
                return new object();
            }

            return new MobileFakeLayer
            {
                Name = Name,
                Group = Group,
                SourceName = SourceName,
                DefinitionExpression = DefinitionExpression,
                LayerVisible = LayerVisible,
                Fields = Fields?.Select(p => p.Clone() as FieldInfo).ToArray() ?? Array.Empty<FieldInfo>(),
                Labels = Labels?.Select(p => p.Clone() as LabelInfo).ToArray() ?? Array.Empty<LabelInfo>(),
                Display = (LayerDisplay)Display.Clone(),
                Interaction = new LayerInteraction
                {
                    CanSelect = Interaction.CanSelect,
                    CanCatch = Interaction.CanCatch,
                    CanEdit = Interaction.CanEdit,
                },
                Renderer = (UniqueValueRendererInfo)Renderer.Clone(),
            };
        }
    }

    /// <summary>
    /// 图层集合的测试替身：把 <c>LayerList</c> 暴露成可添加的入口。
    /// </summary>
    internal sealed class TestLayerCollection : MapLayerCollection
    {
        public void Add(ILayerInfo layer)
        {
            LayerList.Add(layer);
        }
    }

    /// <summary>
    /// 轨迹面板地图宿主的假实现：记录调用，不碰任何地图控件。
    /// </summary>
    internal sealed class FakeTrackMapHost : ITrackMapHost
    {
        public List<GpxDocument> Overlays { get; } = new List<GpxDocument>();

        public List<string> ConvertedPaths { get; } = new List<string>();

        public int ClearOverlayCount { get; private set; }

        public Task LoadOverlayAsync(GpxDocument gpx)
        {
            Overlays.Add(gpx);
            return Task.CompletedTask;
        }

        public Task ConvertToLayerAsync(string gpxPath)
        {
            ConvertedPaths.Add(gpxPath);
            return Task.CompletedTask;
        }

        public void ClearOverlay()
        {
            ClearOverlayCount++;
        }
    }
}
