using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.UI;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Threading.Tasks;
using System.Windows.Input;
using MapBoard.Mapping.Model;
using System.Windows.Controls;
using MapBoard.Util;
using Esri.ArcGISRuntime.Symbology;
using System.Windows;
using Esri.ArcGISRuntime.Mapping;
using Esri.ArcGISRuntime.UI.Controls;
using MapBoard.Wpf.Dialog;
using Esri.ArcGISRuntime.UI.Editing;
using MapBoard.Model;
using MapBoard.Presentation.Services;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 图形编辑器帮助类
    /// </summary>
    public class EditorHelper : IDisposable
    {
        /// <summary>
        /// 正在编辑的要素
        /// </summary>
        private Feature editingFeature;

        /// <summary>
        /// 绘制完成的图形
        /// </summary>
        private Geometry geometry = null;
        private bool oneTapPoint = false;
        private bool stopWhenGeometryChanged = false;
        private TaskCompletionSource tcs;
        private readonly ISettingsService settings;
        public EditorHelper(MainMapView mapView, ISettingsService settings)
        {
            MapView = mapView;
            this.settings = settings;
            GeometryEditor.PropertyChanged += GeometryEditor_PropertyChanged;
            MapView.PreviewMouseRightButtonDown += MapView_PreviewMouseRightButtonDown;
        }

        /// <summary>
        /// 编辑器状态发生改变
        /// </summary>
        public event EventHandler<EditorStatusChangedEventArgs> EditorStatusChanged;

        /// <summary>
        /// 编辑时图形发生改变
        /// </summary>
        public event EventHandler<GeometryUpdatedEventArgs> GeometryChanged;


        /// <summary>
        /// 选择的结点发生改变
        /// </summary>
        public event EventHandler SelectedElementChanged;
        /// <summary>
        /// 正在编辑的要素的属性
        /// </summary>
        public FeatureAttributeCollection Attributes { get; set; }

        public GeometryEditor GeometryEditor => MapView.GeometryEditor;
        public MapLayerCollection Layers => MapView.Layers;

        public MainMapView MapView { get; }

        /// <summary>
        /// 当前正在进行的绘制操作的类型
        /// </summary>
        public EditMode Mode { get; private set; }
        /// <summary>
        /// 停止并不保存
        /// </summary>
        public void Cancel()
        {
            if (Mode == EditMode.None)
            {
                return;
            }
            geometry = null;
            Stop();
        }

        /// <summary>
        /// 绘制新的图形
        /// </summary>
        /// <param name="mode"></param>
        /// <returns></returns>
        public async Task<bool> DrawAsync(GeometryType type, GeometryEditorTool tool)
        {
            if (Layers.Selected is not IMapLayerInfo)
            {
                throw new NotSupportedException("选中的图层不支持编辑");
            }
            var layer = Layers.Selected as IMapLayerInfo;
            if (Attributes != null && settings.RemainAttribute)
            {
                var oldAttributes = Attributes;
                Attributes = FeatureAttributeCollection.Empty(Layers.Selected);
                foreach (var attribute in oldAttributes.Attributes
                    .Where(p => p.Name is not (Parameters.CreateTimeFieldName or Parameters.ModifiedTimeFieldName)))
                {
                    if (Attributes.Attributes.FirstOrDefault(p => p.Name == attribute.Name) is FeatureAttribute newAttr
                        && newAttr.IsCompatibleType(attribute.Value, out object newValue))
                    {
                        newAttr.Value = newValue;
                    }
                }
            }
            else
            {
                Attributes = FeatureAttributeCollection.Empty(Layers.Selected);
            }
            PrepareToDraw(EditMode.Create);
            StartDraw(type, tool ?? new VertexTool());
            await WaitForStopAsync();
            if (geometry != null)
            {
                Feature feature = layer.CreateFeature();
                feature.Geometry = geometry;
                Attributes.SaveToFeature(feature);
                await layer.AddFeatureAsync(feature, FeaturesChangedSource.Draw);
                return true;
            }
            return false;
        }

        /// <summary>
        /// 编辑
        /// </summary>
        /// <returns></returns>
        public async Task EditAsync(IMapLayerInfo layer, Feature feature)
        {
            Attributes = FeatureAttributeCollection.FromFeature(layer, feature);
            PrepareToDraw(EditMode.Edit);
            editingFeature = feature;

            InitializeSnapping();
            GeometryEditor.Start(feature.Geometry.SpatialReference != MapView.Map.SpatialReference ?
               GeometryEngine.Project(feature.Geometry, MapView.Map.SpatialReference) : feature.Geometry);
            await WaitForStopAsync();
            editingFeature = null;
            if (geometry != null)
            {
                UpdatedFeature newFeature = new UpdatedFeature(feature, feature.Geometry, new Dictionary<string, object>(feature.Attributes));
                feature.Geometry = geometry;
                Attributes.SaveToFeature(feature);
                await layer.UpdateFeatureAsync(newFeature, FeaturesChangedSource.Edit);
            }
        }

        /// <summary>
        /// 获取一个用于选择要素矩形
        /// </summary>
        /// <returns></returns>
        public async Task<Envelope> GetEmptyRectangleAsync()
        {
            PrepareToDraw(EditMode.GetGeometry);
            StartDraw(GeometryType.Polygon);
            ShapeTool st = ShapeTool.Create(ShapeToolType.Rectangle);
            GeometryEditor.Tool = st;
            stopWhenGeometryChanged = true;
            await WaitForStopAsync();
            if (geometry is Polygon rect)
            {
                return rect.Extent;
            }
            return null;
        }

        /// 获取一个多点
        /// </summary>
        /// <returns></returns>
        public async Task<Multipoint> GetMultiPointAsync()
        {
            PrepareToDraw(EditMode.GetGeometry);
            StartDraw(GeometryType.Multipoint);
            await WaitForStopAsync();
            Cancel();
            if (geometry is Multipoint point)
            {
                return point;
            }
            return null;
        }

        /// <summary>
        /// 获取一个点
        /// </summary>
        /// <returns></returns>
        public async Task<MapPoint> GetPointAsync()
        {
            oneTapPoint = true;
            PrepareToDraw(EditMode.GetGeometry);
            StartDraw(GeometryType.Point);
            await WaitForStopAsync();
            oneTapPoint = false;
            if (geometry is MapPoint point)
            {
                return point;
            }
            return null;
        }

        /// <summary>
        /// 获取一个多边形
        /// </summary>
        /// <returns></returns>
        public async Task<Polygon> GetPolygonAsync()
        {
            PrepareToDraw(EditMode.GetGeometry);
            StartDraw(GeometryType.Polygon);
            await WaitForStopAsync();
            StopAndSave();
            if (geometry is Polygon rect)
            {
                return rect;
            }
            return null;
        }

        /// <summary>
        /// 获取一条折线
        /// </summary>
        /// <returns></returns>
        public async Task<Polyline> GetPolylineAsync()
        {
            PrepareToDraw(EditMode.GetGeometry);
            StartDraw(GeometryType.Polyline);
            await WaitForStopAsync();
            if (geometry is Polyline line)
            {
                if (line.Parts[0].PointCount > 1)
                {
                    return line;
                }
                return null;
            }
            return null;
        }

        /// <summary>
        /// 获取一个矩形
        /// </summary>
        /// <returns></returns>
        public async Task<Envelope> GetRectangleAsync()
        {
            PrepareToDraw(EditMode.GetGeometry);
            StartDraw(GeometryType.Polygon);
            ShapeTool st = ShapeTool.Create(ShapeToolType.Rectangle);
            GeometryEditor.Tool = st;
            await WaitForStopAsync();
            StopAndSave();
            if (geometry is Polygon rect)
            {
                return rect.Extent;
            }
            return null;
        }

        /// <summary>
        /// 测量面积
        /// </summary>
        /// <returns></returns>
        public void MeasureArea()
        {
            PrepareToDraw(EditMode.MeasureArea);
            StartDraw(GeometryType.Polygon);
        }

        /// <summary>
        /// 测量长度
        /// </summary>
        /// <returns></returns>
        public void MeasureLength()
        {
            PrepareToDraw(EditMode.MeasureLength);
            StartDraw(GeometryType.Polyline);
        }

        /// <summary>
        /// 停止并保存当前结果
        /// </summary>
        public void StopAndSave()
        {
            if (Mode == EditMode.None)
            {
                return;
            }
            geometry = GeometryEditor.Geometry?.EnsureValid();
            Stop();
        }

        /// <summary>
        /// 释放时退订挂在地图视图与编辑器上的事件。
        /// 主窗口关闭或重开时若不退订，旧的编辑器会被窗口的事件链一直钉住。
        /// </summary>
        public void Dispose()
        {
            GeometryEditor.PropertyChanged -= GeometryEditor_PropertyChanged;
            MapView.PreviewMouseRightButtonDown -= MapView_PreviewMouseRightButtonDown;
            EditorStatusChanged = null;
            GeometryChanged = null;
            SelectedElementChanged = null;
        }

        private void GeometryEditor_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(GeometryEditor.Geometry))
            {
                GeometryChanged?.Invoke(sender, new GeometryUpdatedEventArgs(GeometryEditor.Geometry));
                if (oneTapPoint && GeometryEditor.Geometry is MapPoint p && !double.IsNaN(p.X))
                {
                    oneTapPoint = false;
                    StopAndSave();
                }
                if (stopWhenGeometryChanged)
                {
                    StopAndSave();
                }
            }
            else if (e.PropertyName == nameof(GeometryEditor.SelectedElement))
            {
                SelectedElementChanged?.Invoke(sender, new EventArgs());
            }
        }

        private void InitializeSnapping()
        {
            GeometryEditor.SnapSettings.IsEnabled = true;
            GeometryEditor.SnapSettings.IsHapticFeedbackEnabled = true;
            GeometryEditor.SnapSettings.IsFeatureSnappingEnabled = true;
            //GeometryEditor.SnapSettings.IsGeometryGuidesEnabled = true;
            GeometryEditor.SnapSettings.SyncSourceSettings();
            foreach (var ss in GeometryEditor.SnapSettings.SourceSettings)
            {
                if (ss.Source is FeatureLayer fl)
                {
                    var l = Layers.Find(fl);
                    if (l != null)
                    {
                        ss.IsEnabled = l.Interaction.CanCatch;
                    }
                }
            }
        }
        /// <summary>
        /// 鼠标右键单击事件
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void MapView_PreviewMouseRightButtonDown(object sender, MouseButtonEventArgs e)
        {
            var location = MapView.ScreenToLocation(e.GetPosition(MapView)).ToWgs84();
            ContextMenu menu = new ContextMenu();

            MenuItem item = new MenuItem()
            {
                Header = LocationMenuUtility.GetLocationMenuString(location),
            };
            item.Click += (s, e) =>
            {
                Clipboard.SetText(LocationMenuUtility.GetLocationClipboardString(location, settings));
                SnakeBar.Show("已复制经纬度到剪贴板");
            };
            menu.Items.Add(item);

            menu.IsOpen = true;
        }

        /// <summary>
        /// 开始绘制
        /// </summary>
        /// <param name="mode"></param>
        private void PrepareToDraw(EditMode mode)
        {
            stopWhenGeometryChanged = false;
            Mode = mode;
            MapView.CurrentTask = BoardTask.Draw;
            EditorStatusChanged?.Invoke(this, new EditorStatusChangedEventArgs(true));
        }

        private void StartDraw(GeometryType type, GeometryEditorTool tool = null)
        {
            InitializeSnapping();
            GeometryEditor.Start(type);
            GeometryEditor.Tool = tool ?? new VertexTool();
        }
        /// <summary>
        /// 停止绘制
        /// </summary>
        private void Stop()
        {
            Mode = EditMode.None;
            GeometryEditor.Stop();
            tcs?.SetResult();
            tcs = null;
            EditorStatusChanged?.Invoke(this, new EditorStatusChangedEventArgs(false));
            MapView.CurrentTask = BoardTask.Ready;
        }
        private Task WaitForStopAsync()
        {
            tcs = new TaskCompletionSource();
            return tcs.Task;
        }
    }
}
