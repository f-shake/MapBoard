using CommunityToolkit.Maui.Alerts;
using Esri.ArcGISRuntime.UI;
using MapBoard.Mapping;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Services;
using MapBoard.Services.Menus;
using PopupMenuItem = MapBoard.Services.Menus.PopupMenuItem;
#if ANDROID
using MapBoard.Platforms.Android;
#endif

namespace MapBoard.Views
{
    public partial class MapPage : ContentView
    {
        private ISafeAreaService safeArea;

        private IMenuService menuService;

        public MapPage()
        {
            InitializeComponent();
            HandleLongPress();
            // Activity 重建时会先 Unloaded 再 Loaded：卸载时退订，重新加载时挂回并重算留白
            Loaded += MapPage_Loaded;
            Unloaded += MapPage_Unloaded;
        }

        private void MapPage_Loaded(object sender, EventArgs e)
        {
            if (safeArea != null)
            {
                safeArea.Changed -= SafeArea_Changed;
                safeArea.Changed += SafeArea_Changed;
            }
            ApplySafeAreaMargins();
        }

        private void MapPage_Unloaded(object sender, EventArgs e)
        {
            if (safeArea != null)
            {
                safeArea.Changed -= SafeArea_Changed;
            }
        }

        /// <summary>
        /// 地图控件本身。父页面把它注入给需要地图的子视图，也是 <see cref="IMapViewAccessor"/> 的来源。
        /// </summary>
        public MainMapView MapView => map;

        /// <summary>
        /// 由父页面注入：安全区与菜单服务。
        /// </summary>
        public void Initialize(ISafeAreaService safeAreaService, IMenuService menu)
        {
            if (safeArea != null)
            {
                safeArea.Changed -= SafeArea_Changed;
            }
            safeArea = safeAreaService;
            menuService = menu;
            if (safeArea != null)
            {
                safeArea.Changed += SafeArea_Changed;
            }
            ApplySafeAreaMargins();
        }

        private void SafeArea_Changed(object sender, SafeAreaInsets e)
        {
            ApplySafeAreaMargins();
        }

        /// <summary>
        /// 罗盘只避让顶部、比例尺只避让底部，两者互不影响，也不再借用侧栏的内边距资源。
        /// </summary>
        private void ApplySafeAreaMargins()
        {
            SafeAreaInsets insets = safeArea?.Insets ?? SafeAreaInsets.Zero;
            // 罗盘靠右、比例尺靠左，各自只让开自己那一侧；挖孔可能转到右/左，四边都按当前值算
            compass.Margin = new Thickness(0, insets.Top + 8, insets.Right + 8, 0);
            scaleLine.Margin = new Thickness(insets.Left + 8, 0, 0, insets.Bottom + 8);
            // 右侧按钮栈原来固定 72 的底边距（给底栏让位），挖孔/导航条也要叠加
            grdSide.Margin = new Thickness(8, 0, 8 + insets.Right, 72 + insets.Bottom);
        }

        private void HandleLongPress()
        {
            Microsoft.Maui.Handlers.ImageButtonHandler.Mapper.AppendToMapping("MapPageImageButtonHandler", (handler, view) =>
            {

#if WINDOWS
                handler.PlatformView.Holding += (s,e)=>
                {
                };
#endif
#if ANDROID
                handler.PlatformView.LongClick += async (s, e) =>
                {
                    if (view == btnZoomIn)
                    {
                        await map.SetViewpointScaleAsync(map.MapScale / 10);
                    }
                    else if (view == btnZoomOut)
                    {
                        await map.SetViewpointScaleAsync(map.MapScale * 10);
                    }
                    else if (view == btnLocate && map.LocationDisplay != null)
                    {
                        var index = await menuService.ShowMenuAsync(btnLocate,
                                   [
                                    new PopupMenuItem("定位"),
                                    new PopupMenuItem("导航"),
                                    new PopupMenuItem("指南针"),
                                   ], "定位图标模式");
                        if (index >= 0)
                        {
                            map.LocationDisplay.AutoPanMode = (LocationDisplayAutoPanMode)(1 + index);
                        }
                    }
                };
#endif
#if IOS
			handler.PlatformView.UserInteractionEnabled = true;  
			handler.PlatformView.AddGestureRecognizer(new UILongPressGestureRecognizer(HandleLongClick));  
#endif

            });
        }

        private void LocationButton_Click(object sender, EventArgs e)
        {
            map.LocationDisplay.AutoPanMode = LocationDisplayAutoPanMode.Recenter;
#if ANDROID
            if (map.LocationDisplay.DataSource is LocationDataSourceAndroidImpl l)
            {
                string message = l.LastLocationProvider switch
                {
                    LocationDataSourceAndroidImpl.LocationProvider.None => "还未完成定位",
                    LocationDataSourceAndroidImpl.LocationProvider.Gps => "已通过GPS完成定位",
                    LocationDataSourceAndroidImpl.LocationProvider.Network => "已通过网络完成定位",
                    LocationDataSourceAndroidImpl.LocationProvider.Fused => "已通过融合方式完成定位",
                    LocationDataSourceAndroidImpl.LocationProvider.Others => "已通过未知方式完成定位",
                    _ => throw new NotImplementedException(),
                };
                Toast.Make(message).Show();
            }
#endif
        }

        private async void ZoomInButton_Click(object sender, EventArgs e)
        {
            await map.SetViewpointScaleAsync(map.MapScale / 3);
        }

        private async void ZoomOutButton_Click(object sender, EventArgs e)
        {
            await map.SetViewpointScaleAsync(map.MapScale * 3);
        }
    }

}
