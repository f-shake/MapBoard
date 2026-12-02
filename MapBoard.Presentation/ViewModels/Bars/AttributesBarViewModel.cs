using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;

namespace MapBoard.Presentation.ViewModels.Bars
{
    /// <summary>
    /// 属性面板：绘制中显示编辑器里的属性集合，选择态显示选中要素的属性。
    /// </summary>
    public class AttributesBarViewModel : BarViewModelBase
    {
        private FeatureAttributeCollection attributes;

        public AttributesBarViewModel(IMapInteractionService interaction) : base(interaction)
        {
        }

        /// <summary>
        /// 当前要展示的属性集合。
        /// </summary>
        public FeatureAttributeCollection Attributes
        {
            get => attributes;
            private set => SetProperty(ref attributes, value);
        }

        /// <inheritdoc />
        public override void Refresh(InteractionStateChangedEventArgs e)
        {
            if (e.Task == BoardTask.Draw && e.Mode is EditMode.Create or EditMode.Edit)
            {
                Attributes = Interaction.DrawingAttributes;
                SetOpen(true);
            }
            else if (e.Task == BoardTask.Select
                && Interaction.SelectedLayer is IMapLayerInfo layer
                && Interaction.SelectedFeatures.Count == 1)
            {
                Attributes = FeatureAttributeCollection.FromFeature(layer, Interaction.SelectedFeatures[0]);
                SetOpen(true);
            }
            else
            {
                SetOpen(false);
            }
        }

        /// <summary>
        /// 结束绘制并保存。
        /// </summary>
        public void StopAndSave()
        {
            Interaction.StopAndSave();
        }
    }
}
