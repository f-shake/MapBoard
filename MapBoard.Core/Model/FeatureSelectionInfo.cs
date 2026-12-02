using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping.Model;

namespace MapBoard.Model
{
    /// <summary>
    /// 选择的要素信息。
    /// </summary>
    /// <remarks>
    /// B8 从 <c>MapBoard.UI</c> 搬到 Core：选择要素浮窗的 ViewModel 要用它，
    /// 而共享层不能引用界面工程。命名空间保持不变，调用方的 <c>using MapBoard.Model</c> 不受影响。
    /// </remarks>
    public class FeatureSelectionInfo
    {
        public FeatureSelectionInfo(IMapLayerInfo layer, Feature feature, int index)
        {
            Feature = feature;
            Index = index;
            Attributes = FeatureAttributeCollection.FromFeature(layer, feature);
        }

        /// <summary>
        /// 要素相关属性
        /// </summary>
        public FeatureAttributeCollection Attributes { get; set; }

        /// <summary>
        /// 要素
        /// </summary>
        public Feature Feature { get; }

        /// <summary>
        /// 序号
        /// </summary>
        public int Index { get; }
    }
}
