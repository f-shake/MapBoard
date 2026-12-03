using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.UI.Editing;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using PresentationEditMode = MapBoard.Presentation.Models.EditMode;
using PresentationGeometryUpdatedEventArgs = MapBoard.Presentation.Models.GeometryUpdatedEventArgs;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 地图交互门面的桌面实现：把绘制、选择、定位挡在 <see cref="IMapInteractionService"/> 后面。
    /// 两个 helper 仍是实现细节——门面只转发现有能力，不另造一套状态。
    /// </summary>
    /// <remarks>
    /// POI/路径/位置的叠加层在 B8 拆到了 <see cref="IMapOverlayService"/>，门面不再持有 OverlayHelper。
    /// </remarks>
    public class MapInteractionService : IMapInteractionService
    {
        private readonly MainMapView view;
        private readonly EditorHelper editor;
        private readonly SelectionHelper selection;
        private readonly ISettingsService settings;
        private bool disposed;

        /// <summary>
        /// 构造门面。桌面端只有 <see cref="MainMapView"/> 会建它，两个 helper 都非空。
        /// </summary>
        public MapInteractionService(MainMapView view, EditorHelper editor, SelectionHelper selection, ISettingsService settings)
        {
            this.view = view ?? throw new ArgumentNullException(nameof(view));
            this.editor = editor;
            this.selection = selection;
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));

            if (editor != null)
            {
                editor.EditorStatusChanged += Editor_StatusChanged;
                editor.GeometryChanged += Editor_GeometryChanged;
                editor.SelectedElementChanged += Editor_SelectedElementChanged;
            }

            if (selection != null)
            {
                selection.CollectionChanged += Selection_CollectionChanged;
            }

            view.BoardTaskChanged += View_BoardTaskChanged;
        }

        /// <inheritdoc />
        public event EventHandler<InteractionStateChangedEventArgs> StateChanged;

        /// <inheritdoc />
        public event EventHandler<PresentationGeometryUpdatedEventArgs> GeometryChanged;

        /// <inheritdoc />
        public BoardTask CurrentTask => view.CurrentTask;

        /// <inheritdoc />
        public PresentationEditMode Mode => ToPresentationMode(editor?.Mode ?? EditMode.None);

        /// <inheritdoc />
        public bool IsBusy => editor != null && editor.Mode != EditMode.None;

        /// <inheritdoc />
        public bool CanUndo => view.GeometryEditor.CanUndo;

        /// <inheritdoc />
        public bool CanRedo => view.GeometryEditor.CanRedo;

        /// <inheritdoc />
        public bool HasSelectedVertex => view.GeometryEditor.SelectedElement is GeometryEditorVertex;

        /// <inheritdoc />
        public IReadOnlyList<Feature> SelectedFeatures => selection?.SelectedFeatures.ToArray() ?? Array.Empty<Feature>();

        /// <inheritdoc />
        public IReadOnlyCollection<long> SelectedFeatureIds => selection?.SelectedFeatureIDs.ToArray() ?? Array.Empty<long>();

        /// <inheritdoc />
        public FeatureAttributeCollection DrawingAttributes => editor?.Attributes;

        /// <inheritdoc />
        public IMapLayerInfo SelectedLayer => view.Layers?.Selected;

        /// <inheritdoc />
        public async Task<bool> DrawAsync(GeometryType geometryType, MapDrawingTool tool = MapDrawingTool.Vertex)
        {
            EnsureEditor();
            return await editor.DrawAsync(geometryType, ToGeometryEditorTool(tool));
        }

        /// <inheritdoc />
        public async Task<bool> EditSelectedAsync()
        {
            EnsureEditor();
            if (selection.SelectedFeatures.Count != 1)
            {
                return false;
            }
            if (view.Layers.Selected is not IMapLayerInfo layer || !layer.CanEdit)
            {
                return false;
            }
            Feature feature = selection.SelectedFeatures.Single();
            selection.ClearSelection();
            await editor.EditAsync(layer, feature);
            return true;
        }

        /// <inheritdoc />
        public async Task EditAsync(IMapLayerInfo layer, Feature feature)
        {
            EnsureEditor();
            if (layer == null)
            {
                throw new ArgumentNullException(nameof(layer));
            }
            if (feature == null)
            {
                throw new ArgumentNullException(nameof(feature));
            }
            selection.ClearSelection();
            await editor.EditAsync(layer, feature);
        }

        /// <inheritdoc />
        public void StopAndSave()
        {
            EnsureEditor();
            editor.StopAndSave();
        }

        /// <inheritdoc />
        public void Cancel()
        {
            EnsureEditor();
            editor.Cancel();
        }

        /// <inheritdoc />
        public void Undo()
        {
            EnsureNotDisposed();
            if (view.GeometryEditor.CanUndo)
            {
                view.GeometryEditor.Undo();
            }
        }

        /// <inheritdoc />
        public void Redo()
        {
            EnsureNotDisposed();
            if (view.GeometryEditor.CanRedo)
            {
                view.GeometryEditor.Redo();
            }
        }

        /// <inheritdoc />
        public void DeleteSelectedVertex()
        {
            EnsureNotDisposed();
            if (view.GeometryEditor.SelectedElement is GeometryEditorVertex)
            {
                view.GeometryEditor.DeleteSelectedElement();
            }
        }

        /// <inheritdoc />
        public async Task<MapPoint> GetPointAsync()
        {
            EnsureEditor();
            return await editor.GetPointAsync();
        }

        /// <inheritdoc />
        public async Task<Envelope> GetEmptyRectangleAsync()
        {
            EnsureEditor();
            return await editor.GetEmptyRectangleAsync();
        }

        /// <inheritdoc />
        public async Task<Envelope> GetRectangleAsync()
        {
            EnsureEditor();
            return await editor.GetRectangleAsync();
        }

        /// <inheritdoc />
        public async Task<Polygon> GetPolygonAsync()
        {
            EnsureEditor();
            return await editor.GetPolygonAsync();
        }

        /// <inheritdoc />
        public async Task<Polyline> GetPolylineAsync()
        {
            EnsureEditor();
            return await editor.GetPolylineAsync();
        }

        /// <inheritdoc />
        public async Task<Multipoint> GetMultiPointAsync()
        {
            EnsureEditor();
            return await editor.GetMultiPointAsync();
        }

        /// <inheritdoc />
        public double MeasureLength()
        {
            EnsureNotDisposed();
            return view.GeometryEditor.Geometry?.GetLength() ?? 0;
        }

        /// <inheritdoc />
        public double MeasureArea()
        {
            EnsureNotDisposed();
            return view.GeometryEditor.Geometry?.GetArea() ?? 0;
        }

        /// <inheritdoc />
        public Task ClearSelectionAsync()
        {
            EnsureEditor();
            selection.ClearSelection();
            return Task.CompletedTask;
        }

        /// <inheritdoc />
        public async Task SelectAllInCurrentLayerAsync()
        {
            EnsureEditor();
            if (view.Layers.Selected is not IMapLayerInfo layer)
            {
                return;
            }
            FeatureQueryResult result = await layer.Layer.FeatureTable.QueryFeaturesAsync(new QueryParameters());
            Feature[] features = result.ToArray();
            if (features.Length > 0)
            {
                selection.Select(features, true);
            }
        }

        /// <inheritdoc />
        public Task SelectFeaturesAsync(IEnumerable<Feature> features)
        {
            EnsureEditor();
            selection.Select(features, false);
            return Task.CompletedTask;
        }

        /// <inheritdoc />
        public Task SelectFeaturesAsync(IEnumerable<Feature> features, bool clearAll)
        {
            EnsureEditor();
            selection.Select(features, clearAll);
            return Task.CompletedTask;
        }

        /// <inheritdoc />
        public Task UnselectFeaturesAsync(IEnumerable<Feature> features)
        {
            EnsureEditor();
            selection.Unselect(features);
            return Task.CompletedTask;
        }

        /// <inheritdoc />
        public async Task ZoomToSelectedAsync()
        {
            List<Feature> features = SelectedFeatures.Where(p => p.Geometry != null).ToList();
            if (features.Count == 0)
            {
                return;
            }
            Envelope extent = features.Count == 1
                ? features[0].Geometry.Extent
                : GeometryEngine.Union(features.Select(p => p.Geometry))?.Extent;
            if (extent != null)
            {
                await view.ZoomToGeometryAsync(extent, settings);
            }
        }

        /// <inheritdoc />
        public async Task ZoomToLayerAsync(IMapLayerInfo layer)
        {
            if (layer == null)
            {
                throw new ArgumentNullException(nameof(layer));
            }
            Envelope extent = await layer.QueryExtentAsync(new QueryParameters());
            await view.ZoomToGeometryAsync(extent, settings);
        }

        /// <inheritdoc />
        public async Task ZoomToLastExtentAsync()
        {
            await view.TryZoomToLastExtent(settings);
        }

        /// <inheritdoc />
        public Task ZoomToGeometryAsync(Geometry geometry)
        {
            EnsureNotDisposed();
            if (geometry == null)
            {
                throw new ArgumentNullException(nameof(geometry));
            }
            return view.ZoomToGeometryAsync(geometry, settings);
        }

        /// <inheritdoc />
        public void Dispose()
        {
            if (disposed)
            {
                return;
            }
            disposed = true;
            if (editor != null)
            {
                editor.EditorStatusChanged -= Editor_StatusChanged;
                editor.GeometryChanged -= Editor_GeometryChanged;
                editor.SelectedElementChanged -= Editor_SelectedElementChanged;
                editor.Dispose();
            }
            if (selection != null)
            {
                selection.CollectionChanged -= Selection_CollectionChanged;
                selection.Dispose();
            }
            view.BoardTaskChanged -= View_BoardTaskChanged;
            StateChanged = null;
            GeometryChanged = null;
        }

        /// <summary>
        /// 把共享层的绘制工具翻译成 Esri 的工具。返回 null 表示用默认的逐点工具。
        /// </summary>
        private static GeometryEditorTool ToGeometryEditorTool(MapDrawingTool tool) => tool switch
        {
            MapDrawingTool.Vertex => null,
            MapDrawingTool.Freehand => new FreehandTool(),
            MapDrawingTool.Ellipse => ShapeTool.Create(ShapeToolType.Ellipse),
            MapDrawingTool.Arrow => ShapeTool.Create(ShapeToolType.Arrow),
            MapDrawingTool.Rectangle => ShapeTool.Create(ShapeToolType.Rectangle),
            MapDrawingTool.Triangle => ShapeTool.Create(ShapeToolType.Triangle),
            _ => throw new ArgumentOutOfRangeException(nameof(tool)),
        };

        private static PresentationEditMode ToPresentationMode(EditMode mode) => mode switch
        {
            EditMode.None => PresentationEditMode.None,
            EditMode.Create => PresentationEditMode.Create,
            EditMode.Edit => PresentationEditMode.Edit,
            EditMode.GetGeometry => PresentationEditMode.GetGeometry,
            EditMode.MeasureLength => PresentationEditMode.MeasureLength,
            EditMode.MeasureArea => PresentationEditMode.MeasureArea,
            _ => throw new ArgumentOutOfRangeException(nameof(mode)),
        };

        private void EnsureEditor()
        {
            EnsureNotDisposed();
        }

        /// <summary>
        /// 视图关掉之后门面就不可用了，任何直接碰编辑器/视图的成员都要先过这道检查。
        /// </summary>
        private void EnsureNotDisposed()
        {
            if (disposed)
            {
                throw new ObjectDisposedException(nameof(MapInteractionService), "地图视图已关闭");
            }
        }

        private void RaiseStateChanged(IReadOnlyList<Feature> selected = null, IReadOnlyList<Feature> unselected = null, IMapLayerInfo layer = null)
        {
            if (disposed)
            {
                return;
            }
            StateChanged?.Invoke(this, new InteractionStateChangedEventArgs(
                CurrentTask, Mode, CanUndo, CanRedo, HasSelectedVertex, selected, unselected, layer));
        }

        private void Editor_StatusChanged(object sender, EditorStatusChangedEventArgs e) => RaiseStateChanged();

        private void Editor_SelectedElementChanged(object sender, EventArgs e) => RaiseStateChanged();

        private void View_BoardTaskChanged(object sender, BoardTaskChangedEventArgs e) => RaiseStateChanged();

        private void Selection_CollectionChanged(object sender, SelectedFeaturesChangedEventArgs e)
            => RaiseStateChanged(e.Selected, e.UnSelected, e.Layer);

        private void Editor_GeometryChanged(object sender, GeometryUpdatedEventArgs e)
        {
            if (disposed)
            {
                return;
            }
            GeometryChanged?.Invoke(this, new PresentationGeometryUpdatedEventArgs(e.Geometry));
        }
    }
}
