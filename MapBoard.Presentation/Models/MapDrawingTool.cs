namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 绘制工具。对应 Esri 的编辑工具家族，但共享层不能出现那些控件类型，
    /// 所以只表达“用哪种画法”，由各平台实现翻译成具体工具。
    /// 名字前加 <c>Map</c> 是为了避开 <c>Esri.ArcGISRuntime.Data.DrawingTool</c>（重名会导致引用歧义）。
    /// </summary>
    public enum MapDrawingTool
    {
        /// <summary>
        /// 逐点绘制（默认，等价于 Esri 的 VertexTool）
        /// </summary>
        Vertex,

        /// <summary>
        /// 自由绘制
        /// </summary>
        Freehand,

        /// <summary>
        /// 椭圆（Esri 的 ShapeTool Ellipse）
        /// </summary>
        Ellipse,

        /// <summary>
        /// 箭头（Esri 的 ShapeTool Arrow）
        /// </summary>
        Arrow,

        /// <summary>
        /// 矩形（Esri 的 ShapeTool Rectangle）
        /// </summary>
        Rectangle,

        /// <summary>
        /// 三角形（Esri 的 ShapeTool Triangle）
        /// </summary>
        Triangle,
    }
}
