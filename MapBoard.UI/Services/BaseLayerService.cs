using Esri.ArcGISRuntime.Mapping;
using Esri.ArcGISRuntime.UI.Controls;
using MapBoard.Mapping;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Linq;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IBaseLayerService"/> 的桌面实现：在注册表里的每个地图视图中按 <see cref="BaseLayerInfo.TempID"/> 找到对应图层再操作。
    /// </summary>
    /// <remarks>
    /// 这段逻辑原来在 <c>BaseLayersPanel.xaml.cs</c> 的 <c>ChangeLayerProperty</c> 里，
    /// 用的是 B7 引入的可注入 <see cref="IMapViewRegistry"/>（不再遍历只增不减的 static 列表）。
    /// </remarks>
    public sealed class BaseLayerService : IBaseLayerService
    {
        private readonly IMapViewRegistry registry;

        private readonly ISettingsService settings;

        public BaseLayerService(IMapViewRegistry registry, ISettingsService settings)
        {
            this.registry = registry;
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
        }

        /// <inheritdoc />
        public void SetVisible(BaseLayerInfo layer, bool visible)
        {
            ChangeLayerProperty(layer, (arcLayer, _) => arcLayer.IsVisible = visible);
        }

        /// <inheritdoc />
        public void SetOpacity(BaseLayerInfo layer, double opacity)
        {
            ChangeLayerProperty(layer, (arcLayer, _) => arcLayer.Opacity = opacity);
        }

        /// <inheritdoc />
        public void ApplyAdvancedStyles(BaseLayerInfo layer)
        {
            ChangeLayerProperty(layer, (arcLayer, model) => model.ApplyBaseLayerStyles(arcLayer));
        }

        /// <inheritdoc />
        public void RefreshWatermark()
        {
            if (registry == null)
            {
                return;
            }
            foreach (var view in registry.Views)
            {
                if (view is MapView mapView)
                {
                    mapView.SetHideWatermark(settings);
                }
            }
        }

        private void ChangeLayerProperty(BaseLayerInfo baseLayer, Action<Layer, BaseLayerInfo> layerAction)
        {
            if (baseLayer == null || registry == null)
            {
                return;
            }
            foreach (var view in registry.Views)
            {
                if (view is MapView mapView)
                {
                    Basemap basemap = mapView.Map.Basemap;
                    Layer arcBaseLayer = basemap.BaseLayers.FirstOrDefault(p => p.Id == baseLayer.TempID.ToString());
                    if (arcBaseLayer != null)
                    {
                        layerAction(arcBaseLayer, baseLayer);
                    }
                }
            }
        }
    }
}
