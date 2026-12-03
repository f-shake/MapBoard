using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 地图交互门面的假实现：记录命令调用，状态可写。
    /// </summary>
    public sealed class FakeMapInteractionService : IMapInteractionService
    {
        public BoardTask CurrentTask { get; set; }

        public EditMode Mode { get; set; }

        public bool IsBusy { get; set; }

        public bool CanUndo { get; set; }

        public bool CanRedo { get; set; }

        public bool HasSelectedVertex { get; set; }

        public IReadOnlyList<Feature> SelectedFeatures { get; set; } = Array.Empty<Feature>();

        public IReadOnlyCollection<long> SelectedFeatureIds { get; set; } = Array.Empty<long>();

        public FeatureAttributeCollection DrawingAttributes { get; set; }

        public IMapLayerInfo SelectedLayer { get; set; }

        public event EventHandler<InteractionStateChangedEventArgs> StateChanged;
        public event EventHandler<GeometryUpdatedEventArgs> GeometryChanged;

        public int StopAndSaveCount { get; private set; }
        public int CancelCount { get; private set; }
        public int UndoCount { get; private set; }
        public int RedoCount { get; private set; }
        public int DeleteVertexCount { get; private set; }
        public int ClearSelectionCount { get; private set; }
        public List<bool> SelectClearAllFlags { get; } = new List<bool>();
        public List<Geometry> ZoomedGeometries { get; } = new List<Geometry>();

        public void RaiseStateChanged(InteractionStateChangedEventArgs args) => StateChanged?.Invoke(this, args);

        public Task<bool> DrawAsync(GeometryType geometryType, MapDrawingTool tool = MapDrawingTool.Vertex) => Task.FromResult(false);

        public Task<bool> EditSelectedAsync() => Task.FromResult(false);

        public Task EditAsync(IMapLayerInfo layer, Feature feature) => Task.CompletedTask;

        public void StopAndSave() => StopAndSaveCount++;

        public void Cancel() => CancelCount++;

        public void Undo() => UndoCount++;

        public void Redo() => RedoCount++;

        public void DeleteSelectedVertex() => DeleteVertexCount++;

        public Task<MapPoint> GetPointAsync() => Task.FromResult<MapPoint>(null);

        public Task<Envelope> GetEmptyRectangleAsync() => Task.FromResult<Envelope>(null);

        public Task<Envelope> GetRectangleAsync() => Task.FromResult<Envelope>(null);

        public Task<Polygon> GetPolygonAsync() => Task.FromResult<Polygon>(null);

        public Task<Polyline> GetPolylineAsync() => Task.FromResult<Polyline>(null);

        public Task<Multipoint> GetMultiPointAsync() => Task.FromResult<Multipoint>(null);

        public double MeasureLength() => 0;

        public double MeasureArea() => 0;

        public Task ClearSelectionAsync()
        {
            ClearSelectionCount++;
            SelectedFeatures = Array.Empty<Feature>();
            return Task.CompletedTask;
        }

        public Task SelectAllInCurrentLayerAsync() => Task.CompletedTask;

        public Task SelectFeaturesAsync(IEnumerable<Feature> features) => Task.CompletedTask;

        public Task SelectFeaturesAsync(IEnumerable<Feature> features, bool clearAll)
        {
            SelectClearAllFlags.Add(clearAll);
            return Task.CompletedTask;
        }

        public Task UnselectFeaturesAsync(IEnumerable<Feature> features) => Task.CompletedTask;

        public Task ZoomToSelectedAsync() => Task.CompletedTask;

        public Task ZoomToLayerAsync(IMapLayerInfo layer) => Task.CompletedTask;

        public Task ZoomToLastExtentAsync() => Task.CompletedTask;

        public Task ZoomToGeometryAsync(Geometry geometry)
        {
            ZoomedGeometries.Add(geometry);
            return Task.CompletedTask;
        }

        public void Dispose()
        {
        }
    }

    /// <summary>
    /// 叠加层的假实现：记录调用次数。
    /// </summary>
    public sealed class FakeOverlayService : IMapOverlayService
    {
        public int ShowPoisCount { get; private set; }
        public int ClearPoisCount { get; private set; }
        public int ShowRoutesCount { get; private set; }
        public int ClearLocationCount { get; private set; }
        public int ShowLocationCount { get; private set; }
        public PoiInfo LastSelectedPoi { get; private set; }

        public Task ShowPoisAsync(IEnumerable<PoiInfo> pois)
        {
            ShowPoisCount++;
            return Task.CompletedTask;
        }

        public void SelectPoi(PoiInfo poi) => LastSelectedPoi = poi;

        public void ClearPois() => ClearPoisCount++;

        public Task ShowRoutesAsync(IEnumerable<RouteInfo> routes)
        {
            ShowRoutesCount++;
            return Task.CompletedTask;
        }

        public void SelectRoute(RouteInfo route)
        {
        }

        public void SelectStep(RouteStepInfo step)
        {
        }

        public void SetRouteOrigin(MapPoint point)
        {
        }

        public void SetRouteDestination(MapPoint point)
        {
        }

        public void ClearRoutes()
        {
        }

        public void ShowLocation(MapPoint point) => ShowLocationCount++;

        public void ClearLocation() => ClearLocationCount++;
    }

    /// <summary>
    /// POI 搜索服务的假实现。
    /// </summary>
    public sealed class FakePoiSearchService : IPoiSearchService
    {
        public IReadOnlyList<IPoiEngine> Engines { get; set; } = Array.Empty<IPoiEngine>();

        public string LastKeyword { get; private set; }
        public double LastRadius { get; private set; }
        public Envelope LastEnvelope { get; private set; }

        public Task<PoiInfo[]> SearchAroundAsync(IPoiEngine engine, string keyword, MapPoint center, double radius)
        {
            LastKeyword = keyword;
            LastRadius = radius;
            return Task.FromResult(Array.Empty<PoiInfo>());
        }

        public Task<PoiInfo[]> SearchInExtentAsync(IPoiEngine engine, string keyword, Envelope extent)
        {
            LastKeyword = keyword;
            LastEnvelope = extent;
            return Task.FromResult(Array.Empty<PoiInfo>());
        }
    }

    /// <summary>
    /// 逆地理编码服务的假实现。
    /// </summary>
    public sealed class FakeReGeoCodeService : IReGeoCodeService
    {
        public IReadOnlyList<IReGeoCodeEngine> Engines { get; set; } = Array.Empty<IReGeoCodeEngine>();

        public Task<LocationInfo> SearchAsync(IReGeoCodeEngine engine, MapPoint point, double radius)
        {
            return Task.FromResult<LocationInfo>(null);
        }
    }

    /// <summary>
    /// 路径搜索服务的假实现。
    /// </summary>
    public sealed class FakeRouteSearchService : IRouteSearchService
    {
        public IReadOnlyList<IRouteEngine> Engines { get; set; } = Array.Empty<IRouteEngine>();

        public Task<RouteInfo[]> SearchAsync(IRouteEngine engine, RouteType type, MapPoint origin, MapPoint destination)
        {
            return Task.FromResult(Array.Empty<RouteInfo>());
        }
    }

    /// <summary>
    /// 弹窗服务的假实现：记录调用，不弹任何窗口。
    /// </summary>
    public sealed class NoopDialogService : IDialogService
    {
        public List<string> Infos { get; } = new List<string>();
        public List<string> Errors { get; } = new List<string>();
        public bool YesNoResult { get; set; } = true;

        public Task ShowInfoAsync(string title, string message = null)
        {
            Infos.Add(title);
            return Task.CompletedTask;
        }

        public Task ShowErrorAsync(Exception exception, string message = null)
        {
            Errors.Add(message ?? exception?.Message);
            return Task.CompletedTask;
        }

        public Task ShowErrorAsync(string message, string detail = null, string title = "错误")
        {
            Errors.Add(message);
            return Task.CompletedTask;
        }

        public Task<bool> ShowYesNoAsync(string title, string message = null, string detail = null)
        {
            return Task.FromResult(YesNoResult);
        }

        public Task<string> ShowInputAsync(string title, string defaultText = "", bool multiLines = false, int maxLines = 1)
        {
            return Task.FromResult<string>(null);
        }

        public Task<int?> ShowIntInputAsync(string title, int? defaultValue = null)
        {
            return Task.FromResult<int?>(null);
        }

        public Task<double?> ShowDoubleInputAsync(string title, double? defaultValue = null)
        {
            return Task.FromResult<double?>(null);
        }

        public Task<int> ShowSelectItemAsync(string title, IEnumerable<SelectItemOption> items, string extraButtonText = null, Action extraButtonAction = null)
        {
            return Task.FromResult(0);
        }

        public Task<IReadOnlyList<CheckItemOption>> ShowCheckBoxAsync(string title, IEnumerable<CheckItemOption> items, bool needAtLeastOneCheck = false, string extraButtonText = null, Action extraButtonAction = null)
        {
            return Task.FromResult<IReadOnlyList<CheckItemOption>>(Array.Empty<CheckItemOption>());
        }

        public Task ShowErrorsAsync(string title, ICollection<ItemsOperationError> errors)
        {
            return Task.CompletedTask;
        }

        public Task<int> ShowActionSheetAsync(string title, IReadOnlyList<string> options, string cancelText = "取消")
        {
            LastActionSheetTitle = title;
            LastActionSheetOptions = options;
            ActionSheetCallCount++;
            return Task.FromResult(ActionSheetResult);
        }

        /// <summary>
        /// 动作表返回的下标；默认 -1（取消）。
        /// </summary>
        public int ActionSheetResult { get; set; } = -1;

        /// <summary>
        /// 动作表被调用的次数。
        /// </summary>
        public int ActionSheetCallCount { get; private set; }

        /// <summary>
        /// 最近一次动作表的标题。
        /// </summary>
        public string LastActionSheetTitle { get; private set; }

        /// <summary>
        /// 最近一次动作表的选项。
        /// </summary>
        public IReadOnlyList<string> LastActionSheetOptions { get; private set; }

        public Task<string> ShowQuerySqlBuilderAsync(IMapLayerInfo layer)
        {
            return Task.FromResult<string>(null);
        }
    }
}
