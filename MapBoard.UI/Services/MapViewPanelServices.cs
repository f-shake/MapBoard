using MapBoard.Presentation.Services;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// 地图视图子面板（侧栏、图层列表、图层设置、底图面板、三个扩展面板）共享的依赖集合。
    /// </summary>
    /// <remarks>
    /// B11.1：这些面板都是 XAML 里实例化的，构造不了参数，以前各自用静态服务定位取依赖。
    /// 现在由组合根构造这一份集合、窗口在 Initialize 时整包转交给子面板——子面板仍只拿到具体服务，
    /// 不再自己访问容器。新增依赖时在这里加属性，别在面板里再引入服务定位。
    /// </remarks>
    public sealed class MapViewPanelServices
    {
        public MapViewPanelServices(
            ISettingsService settings,
            MapBoard.IO.IFolderPaths folderPaths,
            ILoggerAdapter logger,
            IDialogService dialogs,
            DialogFactory dialogFactory,
            IBaseLayerService baseLayers,
            IPoiSearchService poiSearch,
            IRouteSearchService routeSearch,
            IReGeoCodeService reGeoCode)
        {
            Settings = settings;
            FolderPaths = folderPaths;
            Logger = logger;
            Dialogs = dialogs;
            DialogFactory = dialogFactory;
            BaseLayers = baseLayers;
            PoiSearch = poiSearch;
            RouteSearch = routeSearch;
            ReGeoCode = reGeoCode;
        }

        public ISettingsService Settings { get; }

        public MapBoard.IO.IFolderPaths FolderPaths { get; }

        public ILoggerAdapter Logger { get; }

        public IDialogService Dialogs { get; }

        public DialogFactory DialogFactory { get; }

        public IBaseLayerService BaseLayers { get; }

        public IPoiSearchService PoiSearch { get; }

        public IRouteSearchService RouteSearch { get; }

        public IReGeoCodeService ReGeoCode { get; }
    }
}
