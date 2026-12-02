using Esri.ArcGISRuntime.Ogc;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Common;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 新增 WMS/WMTS 底图对话框。
    /// </summary>
    public class AddWmsLayerViewModel : AddLayerViewModelBase
    {
        private readonly ILoggerAdapter logger;

        private string wmsLayerName;
        private ObservableCollection<object> layers;
        private string layerDisplayMemberPath;
        private object selectedLayer;

        public AddWmsLayerViewModel(BaseLayerType layerType, ILoggerAdapter logger)
        {
            LayerType = layerType;
            this.logger = logger;
            LayerName = "图层";
        }

        /// <summary>
        /// 图层类型，WMS 或 WMTS。
        /// </summary>
        public BaseLayerType LayerType { get; }

        /// <summary>
        /// 图层类型名。
        /// </summary>
        public string TypeName => LayerType.GetName();

        /// <summary>
        /// WMS 或 WMTS 服务的图层名。
        /// </summary>
        public string WmsLayerName
        {
            get => wmsLayerName;
            set => SetProperty(ref wmsLayerName, value);
        }

        /// <summary>
        /// 服务中可选的图层。WMS 用 <c>Name</c> 显示，WMTS 用 <c>Id</c> 显示。
        /// </summary>
        public ObservableCollection<object> Layers
        {
            get => layers;
            private set => SetProperty(ref layers, value);
        }

        /// <summary>
        /// 图层列表显示哪个属性。
        /// </summary>
        public string LayerDisplayMemberPath
        {
            get => layerDisplayMemberPath;
            private set => SetProperty(ref layerDisplayMemberPath, value);
        }

        /// <summary>
        /// 当前选中的服务图层。
        /// </summary>
        public object SelectedLayer
        {
            get => selectedLayer;
            set => SetProperty(ref selectedLayer, value);
        }

        /// <summary>
        /// 查询服务里的图层。
        /// </summary>
        public async Task QueryLayersAsync()
        {
            try
            {
                switch (LayerType)
                {
                    case BaseLayerType.WmsLayer:
                        await QueryWmsLayersAsync();
                        break;

                    case BaseLayerType.WmtsLayer:
                        await QueryWmtsLayersAsync();
                        break;
                }
            }
            catch (Exception ex)
            {
                logger?.Error("查询图层失败", ex);
                Message = "查询失败：" + ex.Message;
            }
        }

        private async Task QueryWmsLayersAsync()
        {
            WmsService service = new WmsService(new Uri(Url));
            await service.LoadAsync();
            ObservableCollection<object> result = new ObservableCollection<object>();
            AddLeaves(service.ServiceInfo.LayerInfos, result);
            Layers = result;
            LayerDisplayMemberPath = "Name";
            SelectedLayer = result.Count > 0 ? result[0] : null;
        }

        private async Task QueryWmtsLayersAsync()
        {
            WmtsService service = new WmtsService(new Uri(Url));
            await service.LoadAsync();
            ObservableCollection<object> result = new ObservableCollection<object>();
            foreach (WmtsLayerInfo layer in service.ServiceInfo.LayerInfos)
            {
                result.Add(layer);
            }
            Layers = result;
            LayerDisplayMemberPath = "Id";
            SelectedLayer = result.Count > 0 ? result[0] : null;
        }

        private static void AddLeaves(IReadOnlyList<WmsLayerInfo> source, ObservableCollection<object> target)
        {
            foreach (WmsLayerInfo layer in source)
            {
                // 只收叶子节点：非叶子是服务里的分组，选它没有实际图层可加
                if (layer.LayerInfos.Count == 0)
                {
                    target.Add(layer);
                }
                else
                {
                    AddLeaves(layer.LayerInfos, target);
                }
            }
        }
    }
}
