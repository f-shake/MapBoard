using CommunityToolkit.Maui.Alerts;
using Esri.ArcGISRuntime.UI;
using MapBoard.Mapping;
using MapBoard.Presentation.Models;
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
        public MapPage()
        {
            InitializeComponent();
            ApplySafeAreaMargins();
            HandleLongPress();
        }

        private void ContentPage_Loaded(object sender, EventArgs e)
        {
            SafeArea.Changed -= SafeArea_Changed;
            SafeArea.Changed += SafeArea_Changed;
            ApplySafeAreaMargins();
        }

        private void ContentPage_Unloaded(object sender, EventArgs e)
        {
            SafeArea.Changed -= SafeArea_Changed;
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
            compass.Margin = new Thickness(0, SafeArea.Top + 8, 8, 0);
            scaleLine.Margin = new Thickness(8, 0, 0, SafeArea.Bottom + 8);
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
                        var map = MainMapView.Current;
                        await map.SetViewpointScaleAsync(map.MapScale / 10);
                    }
                    else if (view == btnZoomOut)
                    {
                        var map = MainMapView.Current;
                        await map.SetViewpointScaleAsync(map.MapScale * 10);
                    }
                    else if (view == btnLocate && map.LocationDisplay != null)
                    {
                        var index = await MenuService.Instance.ShowMenuAsync(btnLocate,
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
            var map = MainMapView.Current;
            await map.SetViewpointScaleAsync(map.MapScale / 3);
        }

        private async void ZoomOutButton_Click(object sender, EventArgs e)
        {
            var map = MainMapView.Current;
            await map.SetViewpointScaleAsync(map.MapScale * 3);
        }
    }

}
