using MapBoard.Mapping.Model;
using System;
using System.Collections.Generic;
using System.Linq;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 选择图层对话框的 ViewModel。
    /// </summary>
    public class SelectLayerViewModel : ViewModelBase
    {
        private MapLayerInfo selectedLayer;

        public SelectLayerViewModel(MapLayerCollection layers, Func<MapLayerInfo, bool> filter, bool excludeSelectedLayer)
        {
            IEnumerable<MapLayerInfo> list = layers.Cast<MapLayerInfo>().Where(filter);
            if (excludeSelectedLayer)
            {
                list = list.Where(p => p != layers.Selected);
            }
            Layers = list.ToList();
        }

        /// <summary>
        /// 可选的图层（已按谓词过滤）。
        /// </summary>
        public List<MapLayerInfo> Layers { get; }

        /// <summary>
        /// 是否有可选的图层。
        /// </summary>
        public bool HasSelectable => Layers.Count > 0;

        /// <summary>
        /// 选中的图层。
        /// </summary>
        public MapLayerInfo SelectedLayer
        {
            get => selectedLayer;
            set => SetProperty(ref selectedLayer, value);
        }

        public override bool Validate()
        {
            if (SelectedLayer == null)
            {
                SetError("没有可选择的图层");
                return false;
            }
            ClearError();
            return true;
        }
    }
}
