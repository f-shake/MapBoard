using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using System;
using System.Collections.Generic;
using System.Linq;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 单个要素的属性列表（新建、编辑、只读查看三种用途）。
    /// </summary>
    /// <remarks>
    /// 属性集合的创建、写回要素与“空日期字段”的恢复都在这里：
    /// 这些是业务规则，不是控件操作，视图只负责把日期控件的事件转成
    /// <see cref="MarkDateTouched"/> 调用、在点“应用”时调用 <see cref="Apply"/>。
    /// </remarks>
    public sealed class AttributeListViewModel : MobileViewModelBase
    {
        private readonly Feature feature;

        /// <summary>
        /// 打开时本来就是空的日期字段。DatePicker 的默认日期是“今天”，双向绑定会在控件初始化时
        /// 把这个默认值写回 <see cref="FeatureAttribute.DateValue"/>，保存前要把没被用户动过的这类字段恢复成空。
        /// </summary>
        private readonly List<FeatureAttribute> originallyEmptyDateAttributes;

        /// <summary>
        /// 用户动过的日期控件对应的字段；未动过的空日期才做恢复。
        /// </summary>
        private readonly HashSet<FeatureAttribute> touchedDateAttributes = new();

        public AttributeListViewModel(IMapLayerInfo layer, Feature feature, AttributeListMode mode)
        {
            ArgumentNullException.ThrowIfNull(layer);
            this.feature = feature ?? throw new ArgumentNullException(nameof(feature));

            Attributes = mode switch
            {
                AttributeListMode.Create => FeatureAttributeCollection.Empty(layer),
                AttributeListMode.Edit or AttributeListMode.View => FeatureAttributeCollection.FromFeature(layer, feature),
                _ => throw new ArgumentOutOfRangeException(nameof(mode)),
            };

            originallyEmptyDateAttributes = Attributes.Attributes
                .Where(attribute => attribute.Type == FieldInfoType.Date && attribute.DateValue == null)
                .ToList();
        }

        /// <summary>
        /// 要显示和编辑的属性集合。
        /// </summary>
        public FeatureAttributeCollection Attributes { get; }

        /// <summary>
        /// 属性行数（视图按它算列表高度）。
        /// </summary>
        public int RowCount => Attributes?.Attributes?.Count ?? 0;

        /// <summary>
        /// 用户动过某个日期字段。视图在 DatePicker 获得焦点时调用。
        /// </summary>
        public void MarkDateTouched(FeatureAttribute attribute)
        {
            if (attribute != null)
            {
                touchedDateAttributes.Add(attribute);
            }
        }

        /// <summary>
        /// 把编辑结果写回要素。
        /// </summary>
        public void Apply()
        {
            Attributes.SaveToFeature(feature);

            // DatePicker 初始化时会把默认的“今天”写回 DateValue；没被用户动过的空日期字段保存后仍为空。
            foreach (FeatureAttribute attribute in originallyEmptyDateAttributes)
            {
                if (!touchedDateAttributes.Contains(attribute)
                    && attribute.DateValue == DateOnly.FromDateTime(DateTime.Today))
                {
                    feature.SetAttributeValue(attribute.Name, null);
                }
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }

    /// <summary>
    /// 属性列表的用途。
    /// </summary>
    public enum AttributeListMode
    {
        /// <summary>
        /// 新建要素：从空属性开始编辑。
        /// </summary>
        Create,

        /// <summary>
        /// 编辑已有要素。
        /// </summary>
        Edit,

        /// <summary>
        /// 只读查看。
        /// </summary>
        View,
    }
}
