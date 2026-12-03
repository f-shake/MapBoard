using CommunityToolkit.Mvvm.Input;
using Esri.ArcGISRuntime.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Util;
using System;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 图层样式：编辑图层的克隆副本，点“应用”才写回原图层。
    /// </summary>
    /// <remarks>
    /// 原实现把克隆副本直接当 BindingContext 绑在视图上，视图既持副本又做写回。
    /// 改成 VM 持有副本后，视图只做“创建 VM（VM 内部克隆）”和“触发 <see cref="ApplyCommand"/>”，
    /// 取消/返回键/关闭按钮丢弃副本的语义不变（不执行命令即可）。
    /// 符号系统与标注依赖桌面端编辑器，这里只有一行说明，不参与克隆写回。
    /// </remarks>
    public sealed class LayerStyleViewModel : MobileViewModelBase
    {
        private readonly IMapLayerInfo rawLayer;

        public LayerStyleViewModel(IMapLayerInfo layer)
        {
            rawLayer = layer ?? throw new ArgumentNullException(nameof(layer));
            Layer = layer.Clone() as IMapLayerInfo
                ?? throw new InvalidOperationException("图层克隆失败");
            ApplyCommand = new RelayCommand(Apply);
        }

        /// <summary>
        /// 正在编辑的克隆副本（视图绑定它的显示与交互设置）。
        /// </summary>
        public IMapLayerInfo Layer { get; }

        /// <summary>
        /// “应用”：把副本写回原图层并立即生效。
        /// </summary>
        public IRelayCommand ApplyCommand { get; }

        /// <summary>
        /// 把副本写回原图层并立即生效。宿主的主按钮回调需要一个同步结果，命令本体走这里。
        /// </summary>
        public void Apply()
        {
            rawLayer.Display = Layer.Display;
            rawLayer.Renderer = Layer.Renderer;
            rawLayer.Labels = Layer.Labels;
            rawLayer.Interaction = Layer.Interaction;
            rawLayer.ApplyStyle();
            rawLayer.Layer.Opacity = Layer.Display.Opacity;
            rawLayer.Layer.MinScale = Layer.Display.MinScale;
            rawLayer.Layer.MaxScale = Layer.Display.MaxScale;
            rawLayer.Layer.RenderingMode = (FeatureRenderingMode)Layer.Display.RenderingMode;
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
