using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.Threading;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Text;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Bars
{
    /// <summary>
    /// 选择条。按钮可用性、选中要素的属性与统计文案在这里；
    /// 导出/编辑菜单、复制移动、分割删除这些要弹对话框或调 FeatureUtility 的动作留给 View。
    /// </summary>
    public class SelectionBarViewModel : BarViewModelBase
    {
        private string message = "正在编辑";
        private FeatureAttributeCollection attributes;
        private bool isLayerEditable;
        private bool canEdit;
        private bool canCut;
        private bool canDelete;
        private bool canMenu;
        private int selectionCount;

        public SelectionBarViewModel(IMapInteractionService interaction) : base(interaction)
        {
        }

        /// <summary>
        /// 提示信息。
        /// </summary>
        public string Message
        {
            get => message;
            set => SetProperty(ref message, value);
        }

        /// <summary>
        /// 单选时选中要素的属性。
        /// </summary>
        public FeatureAttributeCollection Attributes
        {
            get => attributes;
            private set => SetProperty(ref attributes, value);
        }

        /// <summary>
        /// 当前图层是否可编辑。
        /// </summary>
        public bool IsLayerEditable
        {
            get => isLayerEditable;
            private set => SetProperty(ref isLayerEditable, value);
        }

        /// <summary>
        /// 能否编辑选中的唯一要素。
        /// </summary>
        public bool CanEdit
        {
            get => canEdit;
            private set => SetProperty(ref canEdit, value);
        }

        /// <summary>
        /// 能否分割（仅面与线）。
        /// </summary>
        public bool CanCut
        {
            get => canCut;
            private set => SetProperty(ref canCut, value);
        }

        /// <summary>
        /// 能否删除。
        /// </summary>
        public bool CanDelete
        {
            get => canDelete;
            private set => SetProperty(ref canDelete, value);
        }

        /// <summary>
        /// 能否打开操作菜单。
        /// </summary>
        public bool CanMenu
        {
            get => canMenu;
            private set => SetProperty(ref canMenu, value);
        }

        /// <summary>
        /// 当前选中的要素数。
        /// </summary>
        public int SelectionCount
        {
            get => selectionCount;
            private set => SetProperty(ref selectionCount, value);
        }

        /// <inheritdoc />
        public override void Refresh(InteractionStateChangedEventArgs e)
        {
            SetOpen(e.Task == BoardTask.Select);

            int count = Interaction.SelectedFeatures.Count;
            IMapLayerInfo layer = Interaction.SelectedLayer;
            SelectionCount = count;
            IsLayerEditable = layer != null && layer.CanEdit;
            CanEdit = count == 1 && IsLayerEditable;
            CanCut = IsLayerEditable
                && layer != null
                && layer.GeometryType is GeometryType.Polygon or GeometryType.Polyline;
            CanDelete = IsLayerEditable;
            CanMenu = IsLayerEditable;
            Attributes = count == 1 && layer != null
                ? FeatureAttributeCollection.FromFeature(layer, Interaction.SelectedFeatures[0])
                : null;
        }

        /// <summary>
        /// 统计选中要素的数量、长度、面积或点数。
        /// </summary>
        public async Task LoadMessagesAsync()
        {
            IReadOnlyList<Feature> features = Interaction.SelectedFeatures;
            IMapLayerInfo layer = Interaction.SelectedLayer;
            if (layer == null)
            {
                return;
            }
            StringBuilder sb = new StringBuilder($"已选择{features.Count}个图形");
            Message = sb.ToString();
            try
            {
                // 几何统计只能在 UI 线程做（ArcGIS 对象有线程亲和性），选中要素可能有上万个，
                // 所以走分批让出，避免统计期间窗口冻住（B7）
                switch (layer.GeometryType)
                {
                    case GeometryType.Point when features.Count == 1:
                        MapPoint point = features[0].Geometry as MapPoint;
                        sb.Append($"，经度={point.X:0.0000000}，纬度={point.Y:0.0000000}");
                        break;

                    case GeometryType.Envelope:
                        return;

                    case GeometryType.Polyline:
                        double length = 0;
                        await UiThreadBatcher.ForEachAsync(features, p => length += p.Geometry.GetLength());
                        sb.Append("，长度：" + (length < 10000 ? $"{length:0.000}米" : $"{length / 1000:0.000}千米"));
                        break;

                    case GeometryType.Polygon:
                        double perimeter = 0;
                        double area = 0;
                        await UiThreadBatcher.ForEachAsync(features, p =>
                        {
                            perimeter += p.Geometry.GetLength();
                            area += p.Geometry.GetArea();
                        });
                        sb.Append("，周长：" + (perimeter < 10000 ? $"{perimeter:0.000}米" : $"{perimeter / 1000:0.000}千米"));
                        sb.Append("，面积：" + (area < 1_000_000 ? $"{area:0.000}平方米" : $"{area / 1_000_000:0.000}平方千米"));
                        break;

                    case GeometryType.Multipoint:
                        int pointCount = 0;
                        await UiThreadBatcher.ForEachAsync(features, p => pointCount += (p.Geometry as Multipoint).Points.Count);
                        sb.Append($"，{pointCount}个点");
                        break;

                    default:
                        return;
                }
            }
            catch (InvalidOperationException)
            {
                // 选择集合在统计过程中发生改变时会抛，此时不需要继续计算
                return;
            }
            Message = sb.ToString();
        }
    }
}
