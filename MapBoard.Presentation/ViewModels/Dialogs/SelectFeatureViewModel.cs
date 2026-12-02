using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 选择要素吸附小窗。行数据与提示文案在这里；GridView 列与窗口显示留给 View。
    /// </summary>
    public class SelectFeatureViewModel : ViewModelBase
    {
        /// <summary>
        /// 最大显示的要素数量。
        /// </summary>
        public const int MaxCount = 100;

        private readonly IMapInteractionService interaction;
        private readonly MapLayerCollection layers;

        private string message;
        private FeatureSelectionInfo selected;
        private ObservableCollection<FeatureSelectionInfo> selectedFeatures;

        public SelectFeatureViewModel(IMapInteractionService interaction, MapLayerCollection layers)
        {
            this.interaction = interaction;
            this.layers = layers;
        }

        /// <summary>
        /// 提示信息。
        /// </summary>
        public string Message
        {
            get => message;
            private set => SetProperty(ref message, value);
        }

        /// <summary>
        /// 在本窗口中选择的要素。
        /// </summary>
        public FeatureSelectionInfo Selected
        {
            get => selected;
            set
            {
                if (SetProperty(ref selected, value) && value != null)
                {
                    _ = interaction.SelectFeaturesAsync(new[] { value.Feature }, true);
                }
            }
        }

        /// <summary>
        /// 所有选择的要素。
        /// </summary>
        public ObservableCollection<FeatureSelectionInfo> SelectedFeatures
        {
            get => selectedFeatures;
            private set => SetProperty(ref selectedFeatures, value);
        }

        /// <summary>
        /// 列表重建后触发，View 据此重新生成 GridView 列。
        /// </summary>
        public event EventHandler RowsRebuilt;

        /// <summary>
        /// 按当前选择重建行。
        /// </summary>
        public void Refresh(IEnumerable<Feature> selectedFeatures)
        {
            List<Feature> features = selectedFeatures?.ToList() ?? new List<Feature>();
            int count = features.Count;
            if (count < 2)
            {
                return;
            }
            Message = count > MaxCount ? $"共{count}条，显示{MaxCount}条" : $"共{count}条";
            int index = 0;
            List<FeatureSelectionInfo> rows = features
                .Take(MaxCount)
                .Select(p => new FeatureSelectionInfo(layers.Selected, p, ++index))
                .ToList();
            SelectedFeatures = new ObservableCollection<FeatureSelectionInfo>(rows);
            RowsRebuilt?.Invoke(this, EventArgs.Empty);
        }

        /// <summary>
        /// 缩放到某个要素。
        /// </summary>
        public Task ZoomToAsync(FeatureSelectionInfo feature)
        {
            if (feature?.Feature?.Geometry == null)
            {
                return Task.CompletedTask;
            }
            return interaction.ZoomToGeometryAsync(feature.Feature.Geometry);
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
