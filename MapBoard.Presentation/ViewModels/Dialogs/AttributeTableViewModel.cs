using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.Threading;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 属性表。行集合、增删改同步、选择同步与保存都在这里；
    /// DataGrid 的动态列生成依赖 WPF，留给 View。
    /// </summary>
    /// <remarks>
    /// <see cref="LoadAsync"/> 只有在真正加载成功后才把 <see cref="IsLoaded"/> 置真（N2）：
    /// 原实现先置真再 await，失败后对话框仍留在“每图层单实例”的缓存里，下次打开就是一个空白属性表。
    /// </remarks>
    public class AttributeTableViewModel : ViewModelBase
    {
        private readonly IMapLayerInfo layer;
        private readonly IMapInteractionService interaction;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        private readonly HashSet<FeatureAttributeCollection> editedAttributes = new HashSet<FeatureAttributeCollection>();
        private Dictionary<long, FeatureAttributeCollection> feature2Attributes = new Dictionary<long, FeatureAttributeCollection>();

        public AttributeTableViewModel(
            IMapLayerInfo layer,
            IMapInteractionService interaction,
            IDialogService dialog,
            ILoggerAdapter logger)
        {
            this.layer = layer ?? throw new ArgumentNullException(nameof(layer));
            this.interaction = interaction;
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.logger = logger;

            layer.FeaturesChanged += Layer_FeaturesChanged;
            if (interaction != null)
            {
                interaction.StateChanged += Interaction_StateChanged;
            }
        }

        /// <summary>
        /// 要素属性集合。
        /// </summary>
        public ObservableCollection<FeatureAttributeCollection> Attributes { get; private set; }
            = new ObservableCollection<FeatureAttributeCollection>();

        /// <summary>
        /// 是否已经加载完成。
        /// </summary>
        public bool IsLoaded { get; private set; }

        /// <summary>
        /// 编辑过的要素数。
        /// </summary>
        public int EditedFeaturesCount => editedAttributes.Count;

        /// <summary>
        /// 加载整层要素并建立属性包装。
        /// </summary>
        public async Task LoadAsync()
        {
            if (IsLoaded)
            {
                return;
            }
            IReadOnlyList<Feature> features = await layer.GetAllFeaturesAsync();
            ObservableCollection<FeatureAttributeCollection> attributes = new ObservableCollection<FeatureAttributeCollection>();
            // 属性包装要读 ArcGIS 要素，只能在 UI 线程建；整层可能上万条，分批让出（B7）
            await UiThreadBatcher.ForEachAsync(features, p => attributes.Add(FeatureAttributeCollection.FromFeature(layer, p)));
            if (attributes.Count == 0)
            {
                throw new InvalidOperationException("没有任何要素");
            }
            Attributes = attributes;
            feature2Attributes = attributes.ToDictionary(p => p.Feature.GetID());
            IsLoaded = true;
            OnPropertyChanged(nameof(Attributes));
        }

        /// <summary>
        /// 记录某个属性行被编辑过。
        /// </summary>
        public void MarkEdited(FeatureAttributeCollection attribute)
        {
            if (attribute == null)
            {
                return;
            }
            editedAttributes.Add(attribute);
            OnPropertyChanged(nameof(EditedFeaturesCount));
        }

        /// <summary>
        /// 把表格里的勾选同步到地图选择。
        /// </summary>
        public Task SetFeatureSelectedAsync(Feature feature, bool selected)
        {
            if (feature == null || interaction == null)
            {
                return Task.CompletedTask;
            }
            return selected
                ? interaction.SelectFeaturesAsync(new[] { feature }, false)
                : interaction.UnselectFeaturesAsync(new[] { feature });
        }

        /// <summary>
        /// 定位到某个要素。
        /// </summary>
        public async Task LocateAsync(FeatureAttributeCollection attribute)
        {
            if (attribute?.Feature == null || interaction == null)
            {
                return;
            }
            attribute.IsSelected = true;
            await interaction.SelectFeaturesAsync(new[] { attribute.Feature }, false);
            if (attribute.Feature.Geometry != null)
            {
                await interaction.ZoomToGeometryAsync(attribute.Feature.Geometry);
            }
        }

        /// <summary>
        /// 保存被编辑的属性。失败时恢复按钮状态并保留未保存标记（D39）。
        /// </summary>
        public async Task<bool> SaveAsync()
        {
            IsBusy = true;
            try
            {
                List<UpdatedFeature> features = new List<UpdatedFeature>();
                foreach (FeatureAttributeCollection attr in editedAttributes
                    .Where(p => feature2Attributes.ContainsKey(p.Feature.GetID()))
                    .ToList())
                {
                    Dictionary<string, object> oldAttrs = new Dictionary<string, object>(attr.Feature.Attributes);
                    attr.SaveToFeature();
                    features.Add(new UpdatedFeature(attr.Feature, attr.Feature.Geometry, oldAttrs));
                }
                if (features.Count == 0)
                {
                    return true;
                }
                await layer.UpdateFeaturesAsync(features, FeaturesChangedSource.Edit);
                editedAttributes.Clear();
                OnPropertyChanged(nameof(EditedFeaturesCount));
                return true;
            }
            catch (Exception ex)
            {
                logger?.Error("保存属性表失败", ex);
                await dialog.ShowErrorAsync(ex, "保存失败");
                return false;
            }
            finally
            {
                IsBusy = false;
            }
        }

        /// <summary>
        /// 退订事件。对话框关闭时调用。
        /// </summary>
        public void Dispose()
        {
            layer.FeaturesChanged -= Layer_FeaturesChanged;
            if (interaction != null)
            {
                interaction.StateChanged -= Interaction_StateChanged;
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        private void Layer_FeaturesChanged(object sender, FeaturesChangedEventArgs e)
        {
            if (e.AddedFeatures != null)
            {
                foreach (Feature f in e.AddedFeatures)
                {
                    long fid = f.GetID();
                    FeatureAttributeCollection attr = FeatureAttributeCollection.FromFeature(layer, f);
                    Attributes.Add(attr);
                    feature2Attributes[fid] = attr;
                }
            }
            else if (e.DeletedFeatures != null)
            {
                foreach (Feature f in e.DeletedFeatures)
                {
                    long fid = f.GetID();
                    if (feature2Attributes.TryGetValue(fid, out FeatureAttributeCollection attr))
                    {
                        Attributes.Remove(attr);
                        feature2Attributes.Remove(fid);
                    }
                }
            }
            else if (e.UpdatedFeatures != null)
            {
                foreach (UpdatedFeature f in e.UpdatedFeatures)
                {
                    long fid = f.Feature.GetID();
                    if (feature2Attributes.TryGetValue(fid, out FeatureAttributeCollection old))
                    {
                        int index = Attributes.IndexOf(old);
                        Attributes.RemoveAt(index);
                        FeatureAttributeCollection attr = FeatureAttributeCollection.FromFeature(layer, f.Feature);
                        feature2Attributes[fid] = attr;
                        Attributes.Insert(index, attr);
                    }
                }
            }
        }

        /// <summary>
        /// 地图选择变化后同步表格勾选。只认本图层的变化（G4 的门面事件带 Layer）。
        /// </summary>
        private void Interaction_StateChanged(object sender, InteractionStateChangedEventArgs e)
        {
            if (e.Layer != layer || e.Selected.Count + e.Unselected.Count == 0)
            {
                return;
            }
            foreach (Feature feature in e.Selected)
            {
                if (feature2Attributes.TryGetValue(feature.GetID(), out FeatureAttributeCollection attr))
                {
                    attr.IsSelected = true;
                }
            }
            foreach (Feature feature in e.Unselected)
            {
                if (feature2Attributes.TryGetValue(feature.GetID(), out FeatureAttributeCollection attr))
                {
                    attr.IsSelected = false;
                }
            }
        }
    }
}
