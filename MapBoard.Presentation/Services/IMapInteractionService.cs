using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 地图交互门面：绘制、选择、吸附、定位的唯一入口。
    /// 实现方负责把平台控件挡在门面之后，所以这里的签名只出现 Esri 的几何/要素值类型
    /// 与共享层、模型层的类型——不出现任何界面或编辑器控件类型。
    /// 叠加层（POI/路径/位置）在 <see cref="IMapOverlayService"/>。
    /// </summary>
    public interface IMapInteractionService : IDisposable
    {
        /// <summary>
        /// 当前任务（就绪/绘制/选择）
        /// </summary>
        BoardTask CurrentTask { get; }

        /// <summary>
        /// 当前编辑模式
        /// </summary>
        EditMode Mode { get; }

        /// <summary>
        /// 是否正处于绘制/获取几何/测量状态
        /// </summary>
        bool IsBusy { get; }

        /// <summary>
        /// 绘制中是否可以撤销
        /// </summary>
        bool CanUndo { get; }

        /// <summary>
        /// 绘制中是否可以重做
        /// </summary>
        bool CanRedo { get; }

        /// <summary>
        /// 当前是否选中了某个结点
        /// </summary>
        bool HasSelectedVertex { get; }

        /// <summary>
        /// 当前选中的要素
        /// </summary>
        IReadOnlyList<Feature> SelectedFeatures { get; }

        /// <summary>
        /// 当前选中的要素 ID
        /// </summary>
        IReadOnlyCollection<long> SelectedFeatureIds { get; }

        /// <summary>
        /// 任务、模式、可撤销状态或选择发生变化
        /// </summary>
        event EventHandler<InteractionStateChangedEventArgs> StateChanged;

        /// <summary>
        /// 绘制/编辑中的几何发生变化
        /// </summary>
        event EventHandler<GeometryUpdatedEventArgs> GeometryChanged;

        /// <summary>
        /// 开始绘制新图形，直到用户结束或取消才返回。返回是否真的创建了要素。
        /// </summary>
        Task<bool> DrawAsync(GeometryType geometryType, MapDrawingTool tool = MapDrawingTool.Vertex);

        /// <summary>
        /// 编辑当前选中的唯一要素。返回是否保存成功。
        /// </summary>
        Task<bool> EditSelectedAsync();

        /// <summary>
        /// 结束绘制并保存
        /// </summary>
        void StopAndSave();

        /// <summary>
        /// 取消当前绘制/编辑/获取几何
        /// </summary>
        void Cancel();

        /// <summary>
        /// 撤销绘制中的上一步
        /// </summary>
        void Undo();

        /// <summary>
        /// 重做绘制中的下一步
        /// </summary>
        void Redo();

        /// <summary>
        /// 删除当前选中的结点
        /// </summary>
        void DeleteSelectedVertex();

        /// <summary>
        /// 让用户在图上点一个点
        /// </summary>
        Task<MapPoint> GetPointAsync();

        /// <summary>
        /// 让用户在图上拖出一个矩形
        /// </summary>
        Task<Envelope> GetEmptyRectangleAsync();

        /// <summary>
        /// 让用户在图上画一个多边形
        /// </summary>
        Task<Polygon> GetPolygonAsync();

        /// <summary>
        /// 让用户在图上画一条折线
        /// </summary>
        Task<Polyline> GetPolylineAsync();

        /// <summary>
        /// 让用户在图上画一个多点
        /// </summary>
        Task<Multipoint> GetMultiPointAsync();

        /// <summary>
        /// 测量当前绘制中折线的长度
        /// </summary>
        double MeasureLength();

        /// <summary>
        /// 测量当前绘制中多边形的面积
        /// </summary>
        double MeasureArea();

        /// <summary>
        /// 清除选择
        /// </summary>
        Task ClearSelectionAsync();

        /// <summary>
        /// 选中当前图层的全部要素
        /// </summary>
        Task SelectAllInCurrentLayerAsync();

        /// <summary>
        /// 选中指定要素
        /// </summary>
        Task SelectFeaturesAsync(IEnumerable<Feature> features);

        /// <summary>
        /// 取消选中指定要素
        /// </summary>
        Task UnselectFeaturesAsync(IEnumerable<Feature> features);

        /// <summary>
        /// 缩放到当前选中要素
        /// </summary>
        Task ZoomToSelectedAsync();

        /// <summary>
        /// 缩放到指定图层
        /// </summary>
        Task ZoomToLayerAsync(IMapLayerInfo layer);

        /// <summary>
        /// 缩放到上次保存的视野
        /// </summary>
        Task ZoomToLastExtentAsync();

        /// <summary>
        /// 绘制中的要素属性集合。没有在绘制时为空。
        /// </summary>
        FeatureAttributeCollection DrawingAttributes { get; }

        /// <summary>
        /// 当前选中的图层（图层树/图层面板里的选择）。没有选中图层时为 null。
        /// </summary>
        IMapLayerInfo SelectedLayer { get; }

        /// <summary>
        /// 让用户在图上拖出一个矩形。拖完不自动结束，需用户按 Enter 或双击确认——
        /// 与 <see cref="GetEmptyRectangleAsync"/> 的“拖完即返回”不同。
        /// </summary>
        Task<Envelope> GetRectangleAsync();

        /// <summary>
        /// 缩放到指定几何。
        /// </summary>
        Task ZoomToGeometryAsync(Geometry geometry);

        /// <summary>
        /// 选中指定要素。<paramref name="clearAll"/> 为 true 时先清除现有选择。
        /// </summary>
        Task SelectFeaturesAsync(IEnumerable<Feature> features, bool clearAll);

        /// <summary>
        /// 把指定要素交给编辑器进入编辑（会先清除当前选择）。
        /// </summary>
        Task EditAsync(IMapLayerInfo layer, Feature feature);
    }
}
