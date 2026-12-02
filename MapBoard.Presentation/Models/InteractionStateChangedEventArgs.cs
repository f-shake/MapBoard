using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using System;
using System.Collections.Generic;

namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 地图交互状态发生变化。原来的三条通知通道（<c>BoardTaskChanged</c>、编辑器状态、选择集合变化）
    /// 在这里合成一个事件——界面只要订阅一次，就不会漏掉“状态变了但事件没发”的组合。
    /// </summary>
    public class InteractionStateChangedEventArgs : EventArgs
    {
        public InteractionStateChangedEventArgs(
            BoardTask task,
            EditMode mode,
            bool canUndo,
            bool canRedo,
            bool hasSelectedVertex,
            IReadOnlyList<Feature> selected,
            IReadOnlyList<Feature> unselected,
            IMapLayerInfo layer = null)
        {
            Task = task;
            Mode = mode;
            CanUndo = canUndo;
            CanRedo = canRedo;
            HasSelectedVertex = hasSelectedVertex;
            Selected = selected ?? Array.Empty<Feature>();
            Unselected = unselected ?? Array.Empty<Feature>();
            Layer = layer;
        }

        /// <summary>
        /// 本次选择变化所属的图层。属性表据此过滤掉别的图层的选择变化。
        /// </summary>
        public IMapLayerInfo Layer { get; }

        /// <summary>
        /// 当前任务（就绪/绘制/选择）
        /// </summary>
        public BoardTask Task { get; }

        /// <summary>
        /// 当前编辑模式
        /// </summary>
        public EditMode Mode { get; }

        /// <summary>
        /// 绘制中是否可以撤销
        /// </summary>
        public bool CanUndo { get; }

        /// <summary>
        /// 绘制中是否可以重做
        /// </summary>
        public bool CanRedo { get; }

        /// <summary>
        /// 当前是否选中了某个结点（删除键据此决定删结点还是删要素）
        /// </summary>
        public bool HasSelectedVertex { get; }

        /// <summary>
        /// 本次新选中的要素
        /// </summary>
        public IReadOnlyList<Feature> Selected { get; }

        /// <summary>
        /// 本次取消选中的要素
        /// </summary>
        public IReadOnlyList<Feature> Unselected { get; }
    }
}
