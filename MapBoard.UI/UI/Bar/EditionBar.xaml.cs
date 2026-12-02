using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.UI.Editing;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.ViewModels.Bars;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows;
using System.Windows.Controls;
using EditMode = MapBoard.Presentation.Models.EditMode;
using MappingGeometryUpdatedEventArgs = MapBoard.Mapping.GeometryUpdatedEventArgs;

namespace MapBoard.UI.Bar
{
    /// <summary>
    /// 编辑条。标题、提示与按钮可用性由这里算好写进 <see cref="EditionBarViewModel"/>；
    /// 多部分几何的增删手术仍留在这里（D3 分层），命令走门面。
    /// </summary>
    public partial class EditionBar : BarBase
    {
        private bool requestNewPart = false;

        public EditionBar()
        {
            InitializeComponent();
        }

        /// <summary>
        /// 条的状态。
        /// </summary>
        public EditionBarViewModel ViewModel { get; private set; }

        public override double ExpandDistance => 28;

        protected override ExpandDirection ExpandDirection => ExpandDirection.Down;

        public override void Initialize()
        {
            ViewModel = new EditionBarViewModel(MapView.Interaction);
            DataContext = ViewModel;
            ViewModel.OpenStateChanged += ViewModel_OpenStateChanged;
            MapView.Interaction.StateChanged += Interaction_StateChanged;

            // 多部分编辑要读 GeometryEditor 的几何与选中元素，门面没暴露，这部分仍留在 View
            MapView.Editor.GeometryChanged += Editor_GeometryChanged;
            MapView.Editor.SelectedElementChanged += Editor_SelectedElementChanged;
        }

        private void ViewModel_OpenStateChanged(object sender, EventArgs e)
        {
            if (ViewModel.ShouldBeOpen)
            {
                Expand();
            }
            else
            {
                Collapse();
            }
        }

        private void Interaction_StateChanged(object sender, InteractionStateChangedEventArgs e)
        {
            ViewModel.Refresh(e);
            if (e.Task == BoardTask.Draw && e.Mode is EditMode.Create or EditMode.Edit)
            {
                ViewModel.Title = e.Mode == EditMode.Create ? "正在绘制" : "正在编辑";
                ViewModel.Message = "";
            }
            UpdateButtonAndMessage();
        }

        private void Editor_GeometryChanged(object sender, MappingGeometryUpdatedEventArgs e)
        {
            UpdateButtonAndMessage();
            if (requestNewPart
                && e.Geometry is Multipart m
                && m.Parts.Count > 0
                && m.Parts[^1].PointCount > 1)
            {
                requestNewPart = false;

                Geometry geometry = e.Geometry;
                if (geometry is Polyline line)
                {
                    PolylineBuilder builder = new PolylineBuilder(line);
                    Part lastPart = builder.Parts[^1];
                    builder.Parts.Remove(lastPart);
                    IEnumerable<MapPoint> oldPart = lastPart.Points.Take(lastPart.PointCount - 1);
                    MapPoint[] newPart = new[] { lastPart.Points[^1] };
                    builder.Parts.Add(new Part(oldPart));
                    builder.Parts.Add(new Part(newPart));
                    MapView.GeometryEditor.ReplaceGeometry(builder.ToGeometry());
                }
                else if (geometry is Polygon polygon)
                {
                    PolygonBuilder builder = new PolygonBuilder(polygon);
                    Part lastPart = builder.Parts[^1];
                    builder.Parts.Remove(lastPart);
                    IEnumerable<MapPoint> oldPart = lastPart.Points.Take(lastPart.PointCount - 1);
                    MapPoint[] newPart = new[] { lastPart.Points[^1] };
                    builder.Parts.Add(new Part(oldPart));
                    builder.Parts.Add(new Part(newPart));
                    MapView.GeometryEditor.ReplaceGeometry(builder.ToGeometry());
                }
            }
        }

        private void Editor_SelectedElementChanged(object sender, EventArgs e)
        {
            // 如果点击新增部分后又点了其他元素，那么认为需要取消新增部分操作
            if (MapView.GeometryEditor.SelectedElement != null)
            {
                requestNewPart = false;
            }
            UpdateButtonAndMessage();
        }

        /// <summary>
        /// 单击增加部分按钮
        /// </summary>
        private void AddPartButton_Click(object sender, RoutedEventArgs e)
        {
            requestNewPart = true;
            // 清除选中的节点，才能开始下一个部分
            MapView.GeometryEditor.ClearSelection();
        }

        /// <summary>
        /// 单击取消按钮
        /// </summary>
        private void CancelButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Cancel();
        }

        /// <summary>
        /// 获取信息字符串
        /// </summary>
        private string GetMessage()
        {
            Geometry geometry = MapView.GeometryEditor.Geometry;
            if (geometry is MapPoint pp)
            {
                geometry = GeometryEngine.Project(pp, SpatialReferences.Wgs84);
            }
            double la = 0; // Length or Area
            if (geometry is Polyline line)
            {
                la = GeometryUtility.GetLength(line);
            }
            else if (geometry is Polygon gon)
            {
                la = GeometryUtility.GetArea(gon);
            }
            return geometry switch
            {
                MapPoint p => $"，经度 ={p.X:0.0000000}，纬度 ={p.Y:0.0000000}",
                Multipoint mp => $"共{mp.Points.Count}个点",
                Polyline l
                when l.Parts.Count > 0
                && l.Parts[0].PointCount > 0
                && l.Parts.Sum(p => p.PointCount) <= 100
                => $"共{l.Parts.Count}个部分，总长度{(la < 10000 ? $"{la:0.000}米" : $"{la / 1000:0.000}千米")}",
                Polygon p
                 when p.Parts.Count > 0
                 && p.Parts[0].PointCount > 0
                 && p.Parts.Sum(p => p.PointCount) <= 100
                 => $"共{p.Parts.Count}个部分，总面积{(la < 1_000_000 ? $"{la:0.000}平方米" : $"{la / 1_000_000:0.000}平方千米")}",
                Multipart m
                when m.Parts.Count > 0
                && m.Parts[0].PointCount > 0
                && m.Parts.Sum(p => p.PointCount) > 100
                => $"共{m.Parts.Count}个部分，{m.Parts.Sum(p => p.PointCount)}个结点",
                _ => ""
            };
        }

        /// <summary>
        /// 单击完成按钮
        /// </summary>
        private void OkButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Ok();
        }

        private void RedoButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Redo();
        }

        /// <summary>
        /// 单击移除部分按钮
        /// </summary>
        private void RemovePartButton_Click(object sender, RoutedEventArgs e)
        {
            Geometry geometry = MapView.GeometryEditor.Geometry;
            GeometryEditorElement selectedElement = MapView.GeometryEditor.SelectedElement;
            if (geometry is not Multipart m)
            {
                throw new NotSupportedException("只支持对多部分图形增加部分");
            }
            if (m.Parts.Count <= 1)
            {
                throw new Exception("需要包含两个或以上的部分才可删除");
            }
            long partIndex;
            if (selectedElement is GeometryEditorVertex v)
            {
                partIndex = v.PartIndex;
            }
            else if (selectedElement is GeometryEditorMidVertex mv)
            {
                partIndex = mv.PartIndex;
            }
            else if (selectedElement is GeometryEditorPart p)
            {
                partIndex = p.PartIndex;
            }
            else
            {
                throw new NotSupportedException("未知的选中PartIndex");
            }
            List<IEnumerable<Segment>> parts = new List<IEnumerable<Segment>>(m.Parts);
            parts.RemoveAt((int)partIndex);
            MapView.GeometryEditor.ReplaceGeometry(m is Polyline ? new Polyline(parts) : new Polygon(parts));
        }

        /// <summary>
        /// 单击移除选中的结点按钮
        /// </summary>
        private void RemoveSelectedVertexButton_Click(object sender, RoutedEventArgs e)
        {
            GeometryEditorElement selectedElement = MapView.GeometryEditor.SelectedElement;
            if (selectedElement is GeometryEditorVertex)
            {
                ViewModel.DeleteSelectedVertex();
            }
            else
            {
                throw new NotSupportedException("不支持的GeometryEditorElement");
            }
        }

        private void UndoButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Undo();
        }

        private void UpdateButtonAndMessage()
        {
            ViewModel.CanUndo = MapView.GeometryEditor.CanUndo;
            ViewModel.CanRedo = MapView.GeometryEditor.CanRedo;
            ViewModel.CanDeleteSelectedVertex = IsOpen
                && MapView.GeometryEditor.IsStarted
                && MapView.GeometryEditor.SelectedElement is GeometryEditorVertex;
            ViewModel.CanAddPart = IsOpen
                && MapView.GeometryEditor.IsStarted
                && MapView.GeometryEditor.Geometry is Multipart;
            ViewModel.CanRemovePart = IsOpen
                && MapView.GeometryEditor.IsStarted
                && MapView.GeometryEditor.Geometry is Multipart m
                && MapView.GeometryEditor.SelectedElement is GeometryEditorPart or GeometryEditorMidVertex or GeometryEditorVertex
                && m.Parts.Count > 1;
            ViewModel.Message = (!IsOpen || MapView.GeometryEditor.Geometry == null) ? "" : GetMessage();
        }
    }
}
