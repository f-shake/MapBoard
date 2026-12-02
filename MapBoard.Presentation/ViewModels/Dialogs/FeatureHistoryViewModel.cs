using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 要素操作历史。撤销算法在这里；滚动到末尾、窗口禁用等界面动作留给 View。
    /// </summary>
    /// <remarks>
    /// 撤销按“从该条到末尾”倒序执行，成功的步骤不回滚——这是原实现的行为，
    /// 中途失败时只提示“撤销失败”，已经撤掉的步骤保持撤掉。
    /// </remarks>
    public class FeatureHistoryViewModel : ViewModelBase
    {
        private readonly IMapLayerInfo layer;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        public FeatureHistoryViewModel(IMapLayerInfo layer, IDialogService dialog, ILoggerAdapter logger)
        {
            this.layer = layer ?? throw new ArgumentNullException(nameof(layer));
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.logger = logger;
        }

        /// <summary>
        /// 当前图层的操作历史（XAML 直接绑这个集合）。
        /// </summary>
        public IMapLayerInfo Layer => layer;

        /// <summary>
        /// 撤销某一条历史会连带撤销几条。
        /// </summary>
        public int GetUndoCount(FeaturesChangedEventArgs current)
        {
            if (current == null)
            {
                return 0;
            }
            int index = layer.Histories.IndexOf(current);
            return index < 0 ? 0 : layer.Histories.Count - index;
        }

        /// <summary>
        /// 从指定历史条目开始撤销到末尾。
        /// </summary>
        public async Task UndoAsync(FeaturesChangedEventArgs current)
        {
            if (current == null)
            {
                return;
            }
            int index = layer.Histories.IndexOf(current);
            if (index < 0)
            {
                return;
            }
            int count = layer.Histories.Count;
            try
            {
                List<FeaturesChangedEventArgs> changes = new List<FeaturesChangedEventArgs>();
                for (int i = count - 1; i >= index; i--)
                {
                    changes.Add(layer.Histories[i]);
                }
                foreach (FeaturesChangedEventArgs change in changes)
                {
                    if (change.AddedFeatures != null)
                    {
                        await layer.DeleteFeaturesAsync(change.AddedFeatures, FeaturesChangedSource.Undo);
                    }
                    else if (change.DeletedFeatures != null)
                    {
                        await layer.AddFeaturesAsync(change.DeletedFeatures, FeaturesChangedSource.Undo);
                    }
                    else if (change.UpdatedFeatures != null)
                    {
                        List<UpdatedFeature> newFeature = new List<UpdatedFeature>();
                        foreach (UpdatedFeature feature in change.UpdatedFeatures)
                        {
                            newFeature.Add(new UpdatedFeature(feature.Feature));
                            feature.Feature.Geometry = feature.OldGeometry;
                            foreach (KeyValuePair<string, object> attr in feature.OldAttributes)
                            {
                                if (FieldExtension.IsIdField(attr.Key))
                                {
                                    continue;
                                }
                                try
                                {
                                    feature.Feature.SetAttributeValue(attr.Key, attr.Value);
                                }
                                catch (Exception ex)
                                {
                                    logger?.Error("设置属性失败", ex);
                                }
                            }
                        }
                        await layer.UpdateFeaturesAsync(newFeature, FeaturesChangedSource.Undo);
                    }
                }
            }
            catch (Exception ex)
            {
                logger?.Error("撤销失败", ex);
                await dialog.ShowErrorAsync(ex, "撤销失败");
            }
            finally
            {
                // 只把本次被撤销的条目（index 及之后）标记为不可撤销，
                // 且用实时数量而不是进入方法时捕获的旧 count
                int currentCount = layer.Histories.Count;
                for (int i = index; i < currentCount; i++)
                {
                    layer.Histories[i].CanUndo = false;
                }
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
