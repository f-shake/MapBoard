namespace MapBoard.Model
{
    /// <summary>
    /// <see cref="BaseLayerType"/> 的显示名。
    /// </summary>
    /// <remarks>
    /// B8 从 WPF 转换器搬来：新增 WMS 图层的 ViewModel 要拼“新建{0}图层”的标题，
    /// 而共享层不能引用 <c>IValueConverter</c>。转换器保留并转调这里，XAML 不受影响。
    /// </remarks>
    public static class BaseLayerTypeExtensions
    {
        /// <summary>
        /// 取底图类型的显示名。
        /// </summary>
        public static string GetName(this BaseLayerType type)
        {
            return type switch
            {
                BaseLayerType.RasterLayer => "栅格图",
                BaseLayerType.TpkLayer => "切片包",
                BaseLayerType.ShapefileLayer => "Shapefile",
                BaseLayerType.WebTiledLayer => "XYZ瓦片图",
                BaseLayerType.WmsLayer => "WMS",
                BaseLayerType.WmtsLayer => "WMTS",
                _ => type.ToString()
            };
        }
    }
}
