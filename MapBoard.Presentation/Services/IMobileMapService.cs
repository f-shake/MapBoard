using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 地图视图的门面：只暴露界面层与 ViewModel 需要的少量能力。
    /// </summary>
    /// <remarks>
    /// 桌面端有一套更完整的 <see cref="IMapInteractionService"/>（绘制、选择、吸附等）。
    /// 安卓端的地图交互大量依赖控件自身的编辑回调，B11 不整体搬那套门面，
    /// 只把页面级业务（测量入口、缩放到几何、图层列表、定位初始化）收进这个窄接口，
    /// 其余地图操作留在视图里（属于计划约定的“地图控件内部”）。
    /// </remarks>
    public interface IMobileMapService
    {
        /// <summary>
        /// 当前地图状态（就绪/选择/绘制/测量）。
        /// </summary>
        MapViewStatus Status { get; }

        /// <summary>
        /// 地图是否已加载完成。
        /// </summary>
        bool IsLoaded { get; }

        /// <summary>
        /// 地图状态变化。
        /// </summary>
        event EventHandler StatusChanged;

        /// <summary>
        /// 当前可见图层（按渲染顺序）。
        /// </summary>
        IReadOnlyList<IMapLayerInfo> VisibleLayers { get; }

        /// <summary>
        /// 缩放到指定几何。
        /// </summary>
        Task ZoomToGeometryAsync(Geometry geometry);

        /// <summary>
        /// 开始测量长度。
        /// </summary>
        void StartMeasureLength();

        /// <summary>
        /// 开始测量面积。
        /// </summary>
        void StartMeasureArea();

        /// <summary>
        /// 清除地图上的要素选择。
        /// </summary>
        void ClearSelection();

        /// <summary>
        /// 初始化定位显示（启动时调用一次）。
        /// </summary>
        Task InitializeLocationDisplayAsync();
    }
}
