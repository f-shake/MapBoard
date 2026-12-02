using MapBoard.Model;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 底图列表对地图视图的操作入口。
    /// </summary>
    /// <remarks>
    /// 原实现直接遍历视图注册表、在 ArcGIS 的 <c>Basemap.BaseLayers</c> 里按
    /// <see cref="BaseLayerInfo.TempID"/> 找对应图层，那套代码只能用 WPF/ArcGIS 类型，
    /// 所以放在桌面端工程的 Services 里；ViewModel 只表达「要改什么」。
    /// </remarks>
    public interface IBaseLayerService
    {
        /// <summary>
        /// 设置底图在所有地图视图中的可见性。
        /// </summary>
        void SetVisible(BaseLayerInfo layer, bool visible);

        /// <summary>
        /// 设置底图在所有地图视图中的不透明度。
        /// </summary>
        void SetOpacity(BaseLayerInfo layer, double opacity);

        /// <summary>
        /// 把亮度、对比度、伽马、拉伸、渲染器、缩放级别等高级设置应用到所有地图视图。
        /// </summary>
        /// <remarks>
        /// 参数不合法时由 ArcGIS 侧抛异常，调用方捕获后展示给用户（与迁移前一致）。
        /// </remarks>
        void ApplyAdvancedStyles(BaseLayerInfo layer);

        /// <summary>
        /// 按当前 <c>HideWatermark</c> 设置重设所有地图视图的水印。
        /// </summary>
        void RefreshWatermark();
    }
}
