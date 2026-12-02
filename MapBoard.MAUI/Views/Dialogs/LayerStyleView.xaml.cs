using Esri.ArcGISRuntime.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Util;
using MapBoard.Views.Hosting;
using System.Threading.Tasks;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 图层样式的内容视图。
/// </summary>
/// <remarks>
/// 标题栏与“应用/取消”按钮由 <see cref="NativeDialogHost"/> 提供，这里只有正文：显示与交互两组设置。
/// 编辑的是图层的克隆副本，点“应用”才写回原图层；取消、返回键或关闭按钮都丢弃副本。
/// 符号系统与标注依赖桌面端的编辑器，这里只放一行说明。
/// </remarks>
public partial class LayerStyleView : ContentView
{
    private readonly IMapLayerInfo rawLayer;

    public LayerStyleView(IMapLayerInfo layer)
    {
        InitializeComponent();
        rawLayer = layer;
        Layer = layer.Clone() as IMapLayerInfo;
        BindingContext = Layer;
    }

    public IMapLayerInfo Layer { get; }

    /// <summary>
    /// 显示图层样式对话框。
    /// </summary>
    /// <param name="layer">要修改样式的图层。</param>
    /// <returns>true 表示点“应用”且已写回图层；false 表示取消。</returns>
    public static Task<bool> ShowAsync(IMapLayerInfo layer)
    {
        LayerStyleView view = new(layer);
        return NativeDialogHost.ShowAsync(view, new DialogOptions
        {
            Title = "图层样式",
            PrimaryText = "应用",
            SecondaryText = "取消",
        }, view.ApplyAsync);
    }

    private Task<bool> ApplyAsync()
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
        return Task.FromResult(true);
    }
}
