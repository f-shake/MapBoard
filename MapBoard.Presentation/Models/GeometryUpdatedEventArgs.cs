using Esri.ArcGISRuntime.Geometry;
using System;

namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 绘制中的几何发生了变化。界面层用它刷新测量数值与按钮状态。
    /// </summary>
    public class GeometryUpdatedEventArgs : EventArgs
    {
        public GeometryUpdatedEventArgs(Geometry geometry)
        {
            Geometry = geometry;
        }

        /// <summary>
        /// 当前正在绘制/编辑的几何，取消或结束时为 null
        /// </summary>
        public Geometry Geometry { get; }
    }
}
