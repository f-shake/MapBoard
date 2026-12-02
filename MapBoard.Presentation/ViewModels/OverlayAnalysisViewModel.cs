using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Util;
using System.Collections.ObjectModel;
using System.Linq;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 叠加分析对话框的 ViewModel。
    /// </summary>
    public class OverlayAnalysisViewModel : ViewModelBase
    {
        private readonly MapLayerCollection allLayers;
        private OverlayAnalysisOperation operation = OverlayAnalysisOperation.Intersect;
        private ObservableCollection<IMapLayerInfo> layers;
        private MapLayerInfo selectedLayer;

        public OverlayAnalysisViewModel(MapLayerCollection layers, IMapLayerInfo mainLayer)
        {
            allLayers = layers;
            MainLayer = mainLayer;
            UpdateSelectableLayers();
        }

        /// <summary>
        /// 输入图层。
        /// </summary>
        public IMapLayerInfo MainLayer { get; }

        /// <summary>
        /// 可叠加的图层。
        /// </summary>
        public ObservableCollection<IMapLayerInfo> Layers
        {
            get => layers;
            private set => SetProperty(ref layers, value);
        }

        /// <summary>
        /// 拓扑操作。
        /// </summary>
        public OverlayAnalysisOperation Operation
        {
            get => operation;
            set
            {
                if (SetProperty(ref operation, value))
                {
                    // 操作变了，可选图层跟着换；原来这里不清空选中项，可能把已经不在列表里的图层带出去
                    SelectedLayer = null;
                    UpdateSelectableLayers();
                }
            }
        }

        /// <summary>
        /// 选中的叠加图层。
        /// </summary>
        public MapLayerInfo SelectedLayer
        {
            get => selectedLayer;
            set
            {
                if (SetProperty(ref selectedLayer, value))
                {
                    OnPropertyChanged(nameof(CanConfirm));
                }
            }
        }

        /// <summary>
        /// 选中了图层才允许确定。
        /// </summary>
        public bool CanConfirm => SelectedLayer != null;

        /// <summary>
        /// 按当前操作与主图层几何类型重算可叠加图层。
        /// </summary>
        public void UpdateSelectableLayers()
        {
            var list = allLayers.Cast<MapLayerInfo>()
                .Where(p => p != allLayers.Selected)
                .Where(p => OverlayAnalysisUtility.GetValidAnotherLayerGeometryType(Operation, MainLayer.GeometryType).Contains(p.GeometryType));
            Layers = [.. list];
        }

        public override bool Validate()
        {
            if (SelectedLayer == null)
            {
                SetError("未指定目标图层");
                return false;
            }
            ClearError();
            return true;
        }
    }
}

