using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.UI.Controls;
using MapBoard.Mapping;
using MapBoard.UI.Services;
using System;
using System.Threading.Tasks;

namespace MapBoard.UI.Extension
{
    /// <summary>
    /// 网络API扩展面板基类
    /// </summary>
    public abstract class ExtensionPanelBase : UserControlBase
    {
        protected ExtensionPanelBase()
        {
            // UserControlBase 会把 DataContext 设成控件自身；面板的 ViewModel 要等 Initialize()
            // 才建，这期间绑到面板上会为每个已迁走的属性记一条“找不到路径”的绑定错误。
            // 设 null 阻断继承，等 OnViewInitialized() 里再设成 ViewModel。
            DataContext = null;
        }

        /// <summary>
        /// 请求用户在地图上点击一个点
        /// </summary>
        /// <returns></returns>
        /// <exception cref="NotSupportedException"></exception>
        public async Task<MapPoint> GetPointAsync()
        {
            if (MapView is MainMapView m)
            {
                return await m.Editor.GetPointAsync();
            }
            else
            {
                throw new NotSupportedException();
            }
        }

        /// <summary>
        /// 初始化
        /// </summary>
        /// <param name="mapView"></param>
        /// <exception cref="NotSupportedException"></exception>
        public void Initialize(GeoView mapView)
        {
            if (mapView is not IMapBoardGeoView)
            {
                throw new NotSupportedException("应实现IMapBoardGeoView接口");
            }
            MapView = mapView;
            OnViewInitialized();
        }

        /// <summary>
        /// 地图注入完成后调用。子类在这里构造自己的 ViewModel。
        /// </summary>
        protected virtual void OnViewInitialized()
        {
        }

        /// <summary>
        /// 共享依赖集合（由宿主侧栏在 Initialize 之前转交，B11.1 起不再读静态服务）。
        /// </summary>
        public MapViewPanelServices Services { get; set; }

        /// <summary>
        /// 地图
        /// </summary>
        public GeoView MapView { get; private set; }

        /// <summary>
        /// 覆盖层
        /// </summary>
        public OverlayHelper Overlay => (MapView as IMapBoardGeoView).Overlay;

        /// <summary>
        /// 当前宿主是否支持在地图上选点。GPX 工具箱注入的是没有编辑器的 <see cref="GpxMapView"/>，
        /// 面板据此隐藏选点与导入按钮，避免点下去抛 <see cref="NotSupportedException"/>（N1）。
        /// </summary>
        public bool SupportsMapPicking => MapView is MainMapView;
    }
}
