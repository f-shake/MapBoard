using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using Esri.ArcGISRuntime.Rasters;
using Esri.ArcGISRuntime.Maui;
using MapBoard.Mapping;
using MapBoard.Model;
using System.ComponentModel;
using System.Drawing;
using System.Runtime.InteropServices;
using Newtonsoft.Json.Linq;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Reflection;
using System.Text.RegularExpressions;
using System.Threading.Tasks;
using Map = Esri.ArcGISRuntime.Mapping.Map;
using Esri.ArcGISRuntime.UI;
using static MapBoard.Util.GeometryUtility;
using FubarDev.FtpServer.FileSystem.DotNet;
using FubarDev.FtpServer;
using MapBoard.Services;
using MapBoard.Views;
using static Microsoft.Maui.ApplicationModel.Permissions;
using Microsoft.Maui.Controls.Shapes;
using MapBoard.Mapping.Model;
using System.Xml.Linq;
using MapBoard.IO;
using CommunityToolkit.Maui.Alerts;
using MapBoard.Diagnostics;
using MapBoard.Models;
using MapBoard.Services.Menus;
using MapBoard.Views.Dialogs;
using SafeAreaInsets = MapBoard.Presentation.Models.SafeAreaInsets;
using System.Collections.ObjectModel;
using CommunityToolkit.Maui.Animations;



#if ANDROID
using MapBoard.Platforms.Android;
#endif

namespace MapBoard.Views
{
    public partial class MainPage : ContentPage
    {
        public const int AnimationDurationMs = 250;

        /// <summary>
        /// 侧栏与浮条的基础内边距，安全区顶部在此基础上叠加。
        /// </summary>
        private const double PanelPaddingBase = 4;

        /// <summary>
        /// 平板/横屏浮动底栏离屏幕边缘的固定距离，安全区的右、下再叠加。
        /// </summary>
        private const double FloatingBottomBarMargin = 16;

        /// <summary>
        /// 浮动底栏每个按钮占的宽度。
        /// </summary>
        private const double BottomBarButtonWidth = 60;

        private SidePanelInfo[] sidePanels;
        private readonly Microsoft.Maui.Controls.Grid[] safeAreaContainers;
        private readonly bool isTabletLayout;

        private Dictionary<Type, SidePanelInfo> type2SidePanels;
        public MainPage()
        {
            if (Current != null)
            {
                throw new Exception("仅允许一个实例");
            }
            Current = this;
            InitializeComponent();
            InitializeSidePanels();

            //所有侧栏与浮条的容器都由安全区统一给内边距，不再共用一个会被状态栏改写的资源
            safeAreaContainers = [cTrack, cSearch, cEdit, track, ftp, layer, baseLayer, import];
            SafeArea.Changed += SafeArea_Changed;
            Unloaded += MainPage_Unloaded;

            //大屏设备，底部操作栏在右下角悬浮
            isTabletLayout = DeviceInfo.Idiom != DeviceIdiom.Phone;
            if (isTabletLayout)
            {
                ApplyTabletBottomBarLayout();
            }
            ApplySafeArea();

            TrackService.CurrentChanged += TrackService_CurrentChanged;

            TileCacheDbContext.InitializeAsync().Wait();
        }

        /// <summary>
        /// 平板/横屏时把底部工具栏从整条底栏挪到地图右下角悬浮。
        /// </summary>
        private void ApplyTabletBottomBarLayout()
        {
            grdMain.RowDefinitions.RemoveAt(grdMain.RowDefinitions.Count - 1);
            Microsoft.Maui.Controls.Grid.SetRow(bdBottom, Microsoft.Maui.Controls.Grid.GetRow(bdBottom) - 1);
            bdBottom.HorizontalOptions = LayoutOptions.End;
            bdBottom.VerticalOptions = LayoutOptions.End;
            bdBottom.WidthRequest = (bdBottom.Content as Microsoft.Maui.Controls.Grid).Children.Count * BottomBarButtonWidth;
            bdBottom.StrokeShape = new RoundRectangle() { CornerRadius = new CornerRadius(8), Shadow = null };
        }

        /// <summary>
        /// 按当前安全区刷新侧栏留白与底部工具栏边距，旋转、分屏后由 <see cref="SafeArea.Changed"/> 触发。
        /// </summary>
        private void ApplySafeArea()
        {
            // MAUI 10 会把页面的系统栏内边距加回来（Android 上 SafeAreaEdges 在导航宿主里不生效，
            // 见 dotnet/maui#34472），所以 MainActivity 在平台层把页面内边距清零、页面从 y=0 开始。
            // 因此这里按真正的安全区给控件补留白——只补一次。
            //
            // 注意：这些容器在 XAML 里必须显式写 SafeAreaEdges="None"。MAUI 10 会按默认 Container
            // 给 Layout 自动补系统栏内边距；漏写时这里的 SafeArea.Top 就成了第二次留白，侧栏顶部会
            // 多出一个状态栏高度（B10.2 实测：标题 top=304px，其中 136px 是 MAUI 自动补的）。
            var padding = new Thickness(PanelPaddingBase, SafeArea.Top + PanelPaddingBase, PanelPaddingBase, PanelPaddingBase);
            foreach (var container in safeAreaContainers)
            {
                container.Padding = padding;
            }

            if (isTabletLayout)
            {
                //底部工具栏浮在地图上，右、下再让开导航条
                bdBottom.Margin = new Thickness(
                    FloatingBottomBarMargin,
                    FloatingBottomBarMargin,
                    FloatingBottomBarMargin + SafeArea.Right,
                    FloatingBottomBarMargin + SafeArea.Bottom);
            }
            else
            {
                //整条底栏落在导航条上方
                bdBottom.Padding = new Thickness(0, 0, 0, SafeArea.Bottom);
            }
        }

        private void SafeArea_Changed(object sender, SafeAreaInsets e)
        {
            ApplySafeArea();
        }

        private void MainPage_Unloaded(object sender, EventArgs e)
        {
            SafeArea.Changed -= SafeArea_Changed;
        }

        public static MainPage Current { get; private set; }

        public async Task CheckAndRequestLocationPermission()
        {
            while ((await CheckStatusAsync<LocationAlways>()) != PermissionStatus.Granted)
            {
                if (ShouldShowRationale<LocationAlways>())
                {
                    await DisplayAlert("需要权限", "该应用需要定位权限，否则无法正常工作", "确定");
                }
                else
                {
                    await DisplayAlert("需要权限", "该应用需要定位权限，否则无法正常工作", "进入设置");
                    AppInfo.ShowSettingsUI();
                    return;
                }
                await RequestAsync<LocationAlways>();
            }

            while ((await CheckStatusAsync<LocationWhenInUse>()) != PermissionStatus.Granted)
            {
                if (ShouldShowRationale<LocationWhenInUse>())
                {
                    await DisplayAlert("需要权限", "该应用需要定位权限，否则无法正常工作", "确定");
                }
                else
                {
                    await DisplayAlert("需要权限", "该应用需要定位权限，否则无法正常工作", "进入设置");
                    AppInfo.ShowSettingsUI();
                    return;
                }
                await RequestAsync<LocationWhenInUse>();
            }

#if ANDROID
            var a = await CheckStatusAsync<AndroidNotificationPermission>();
            if ((await CheckStatusAsync<AndroidNotificationPermission>()) != PermissionStatus.Granted)
            {
                await DisplayAlert("需要权限", "该应用需要通知权限，否则定位无法持续工作", "确定");
                _ = RequestAsync<AndroidNotificationPermission>();
            }
#endif
        }

        public void CloseAllPanel()
        {
            if (sidePanels.Any(p => p.IsOpened && !p.Standalone))
            {
                foreach (var panel in sidePanels.Where(p => p.IsOpened && !p.Standalone))
                {
                    ClosePanel(panel.Type);
                    panel.IsOpened = false;
                }
            }
        }

        public void ClosePanel<T>()
        {
            ClosePanel(typeof(T));
        }

        public bool IsAnyNotStandalonePanelOpened()
        {
            return type2SidePanels.Values.Where(p => !p.Standalone).Any(p => p.IsOpened);
        }
        public void OpenOrClosePanel<T>()
        {
            Type type = typeof(T);
            if (type2SidePanels[type].IsOpened)
            {
                ClosePanel<T>();
            }
            else
            {
                OpenPanel<T>();
            }
        }

        public async void OpenPanel<T>()
        {
            var type = typeof(T);
            CloseAllPanel();
            SidePanelInfo panel = type2SidePanels[type];
            panel.Content.OnPanelOpening();
            panel.IsOpened = true;
            Task<bool> task;
            if (panel.Length > 0)
            {
                task = panel.Container.TranslateTo(0, 0);
            }
            else
            {
                panel.Container.Opacity = 0;
                panel.Container.IsVisible = true;
                task = panel.Container.FadeTo(1);
            }

            await task;
            //上面的await执行完毕的时候，其实还没有完全展开
            await Task.Delay(50);
            panel.Content.OnPanelOpened();
        }

        private async void AddGeometryButton_Clicked(object sender, EventArgs e)
        {
            if (MainMapView.Current.CurrentStatus is not Models.MapViewStatus.Ready)
            {
                return;
            }
            CloseAllPanel();
            var layers = MainMapView.Current.Layers
                .OfType<IMapLayerInfo>()
                .Where(p => p.LayerVisible)
                .Where(p => p.CanEdit)
                .Select(p => new PopupMenuItem(p.Name) { Tag = p })
                .ToList();
            if (layers.Count == 0)
            {
                await Toast.Make("不存在任何可见可编辑图层").Show();
                return;
            }
            var result = await MenuService.Instance.ShowMenuAsync(sender as View, layers);
            if (result >= 0)
            {
                MainMapView.Current.Editor.StartDraw(layers[result].Tag as IMapLayerInfo);
            }
        }

        private async Task CheckCrashAsync()
        {
            var file = Directory.EnumerateFiles(FolderPaths.LogsPath, "Crash*.log")
                .OrderByDescending(p => p)
                .FirstOrDefault();
            if (file != null && file != MobileConfig.Instance.LastCrashFile)
            {
                MobileConfig.Instance.LastCrashFile = file;
                MobileConfig.Instance.Save();
                await DisplayAlert("上一次崩溃", File.ReadAllText(file), "确定");
            }
        }

        private void ClosePanel(Type type)
        {
            var panel = type2SidePanels[type];
            if (panel.Length == 0)
            {
                panel.Container.FadeTo(0).ContinueWith(t =>
                {
                    MainThread.BeginInvokeOnMainThread(() =>
                    {
                        panel.Container.IsVisible = false;
                    });
                });
            }
            else
            {
                switch (panel.Direction)
                {
                    case SwipeDirection.Right:
                        panel.Container.TranslateTo(panel.Length, 0);
                        break;
                    case SwipeDirection.Left:
                        panel.Container.TranslateTo(-panel.Length, 0);
                        break;
                    case SwipeDirection.Up:
                        panel.Container.TranslateTo(0, -panel.Length);
                        break;
                    case SwipeDirection.Down:
                        panel.Container.TranslateTo(0, panel.Length);
                        break;
                }
            }
            type2SidePanels[type].IsOpened = false;
            if (type2SidePanels[type].Content is ISidePanel s)
            {
                s.OnPanelClosed();
            }
        }

        private async void ContentPage_Loaded(object sender, EventArgs e)
        {
            if (Window != null)
            {
                Window.Title = "地图画板";
            }
            MainMapView.Current.GeoViewTapped += (s, e) => CloseAllPanel();
            MainMapView.Current.MapViewStatusChanged += MapView_BoardTaskChanged;
            MainMapView.Current.MapLoaded += Current_MapLoaded;

            InitializeFromConfigs();

            await CheckAndRequestLocationPermission();

            await CheckCrashAsync();

            await MainMapView.Current.InitializeLocationDisplayAsync();

            // 启动窗口到此结束：之后产生的绑定失败归到核心流程那一段
            BindingFailureCollector.Dump("startup");
        }

        private void Current_MapLoaded(object sender, EventArgs e)
        {
            MainMapView.Current.SearchOverlay.SearchResultDisplayChanged -= SearchOverlay_SearchResultDisplayChanged;
            MainMapView.Current.SearchOverlay.SearchResultDisplayChanged += SearchOverlay_SearchResultDisplayChanged;
        }

        private void FtpTapGestureRecognizer_Tapped(object sender, TappedEventArgs e)
        {
            OpenOrClosePanel<FtpView>();
        }
        private void ImportButton_Clicked(object sender, EventArgs e)
        {
            OpenOrClosePanel<ImportView>();
        }

        private void InitializeFromConfigs()
        {
            SetScreenAlwaysOn(MobileConfig.Instance.ScreenAlwaysOn);
            MobileConfig.Instance.PropertyChanged += (s, e) =>
            {
                switch (e.PropertyName)
                {
                    case nameof(MobileConfig.ScreenAlwaysOn):
                        SetScreenAlwaysOn(MobileConfig.Instance.ScreenAlwaysOn);
                        break;
                }
            };

            void SetScreenAlwaysOn(bool on)
            {
#if ANDROID
                if (on)
                {
                    Platform.CurrentActivity.Window.AddFlags(Android.Views.WindowManagerFlags.KeepScreenOn);
                }
                else
                {
                    Platform.CurrentActivity.Window.ClearFlags(Android.Views.WindowManagerFlags.KeepScreenOn);
                }
#endif
            }
        }

        private void InitializeSidePanels()
        {
            sidePanels =
            [
                new SidePanelInfo(layer, layerView),
                new SidePanelInfo(track, trackView),
                new SidePanelInfo(ftp, ftpView),
                new SidePanelInfo(baseLayer, baseLayerView),
                new SidePanelInfo(import, importView),
                new SidePanelInfo(cTrack, tbar),
                new SidePanelInfo(cEdit, ebar),
                new SidePanelInfo(cSearch, sbar)
            ];
            type2SidePanels = sidePanels.ToDictionary(p => p.Type);

            foreach (var panel in sidePanels)
            {
                int length = panel.Length;
                if (length == 0)
                {
                    continue;
                }
                switch (panel.Direction)
                {
                    case SwipeDirection.Right:
                        panel.Container.WidthRequest = length;
                        panel.Container.TranslationX = length;
                        break;
                    case SwipeDirection.Left:
                        panel.Container.WidthRequest = length;
                        panel.Container.TranslationX = -length;
                        break;
                    case SwipeDirection.Up:
                        panel.Container.HeightRequest = length;
                        panel.Container.TranslationY = -length;
                        break;
                    case SwipeDirection.Down:
                        panel.Container.HeightRequest = length;
                        panel.Container.TranslationY = length;
                        break;
                    default:
                        break;
                }
            }
        }

        private void LayerButton_Click(object sender, EventArgs e)
        {
            if (MainMapView.Current.CurrentStatus == MapViewStatus.Ready)
            {
                OpenOrClosePanel<LayerListView>();
            }
        }

        private void MapView_BoardTaskChanged(object sender, EventArgs e)
        {
            if (MainMapView.Current.CurrentStatus is MapViewStatus.Select or MapViewStatus.Draw)
            {
                OpenPanel<EditBar>();
            }
            else
            {
                ClosePanel<EditBar>();
            }
        }

        private async void MenuButton_Clicked(object sender, EventArgs e)
        {
            var index = await MenuService.Instance.ShowMenuAsync(sender as View,
                [
                    new PopupMenuItem("测量长度"),
                    new PopupMenuItem("测量面积"),
                    new PopupMenuItem("设置"),
                    new PopupMenuItem("退出")
                ]);
            switch (index)
            {
                case 0:
                    MainMapView.Current.Editor.StartMeasureLength();
                    break;
                case 1:
                    MainMapView.Current.Editor.StartMeasureArea();
                    break;
                case 2:
                    await SettingView.ShowAsync();
                    break;
                case 3:
                    if (TrackService.Current != null)
                    {
                        if (!await MainPage.Current.DisplayAlert("退出", "正在进行轨迹记录，是否停止？", "是", "否") == true)
                        {
                            return;
                        }
                        else
                        {
#if ANDROID
                            (Platform.CurrentActivity as MainActivity).StopTrackService();
#else
                            throw new NotImplementedException();
#endif
                        }
                    }
                        //统一走 Activity 的 ExitApp：Application.Quit 在 Android 上只 finish Activity、
                        //不结束进程，重新打开会复现 “window already associated with an active Activity”
                        if (Platform.CurrentActivity is MainActivity activity)
                        {
                        activity.ExitApp();
                        }
                        else
                        {
                        Application.Current.Quit();
                        }
                    break;
            }
        }

        private async void MeterButton_Clicked(object sender, EventArgs e)
        {
            var index = await MenuService.Instance.ShowMenuAsync(sender as View,
                [
                    new PopupMenuItem("测量长度"),
                    new PopupMenuItem("测量面积"),
                ]);
            switch (index)
            {
                case 0:
                    MainMapView.Current.Editor.StartMeasureLength();
                    break;
                case 1:
                    MainMapView.Current.Editor.StartMeasureArea();
                    break;
            }
        }
        private void SearchOverlay_SearchResultDisplayChanged(object sender, SearchOverlayHelper.SearchResultDisplayChangedEventArgs e)
        {
            if (e.IsVisible)
            {
                OpenPanel<SearchResultBar>();
            }
            else
            {
                ClosePanel<SearchResultBar>();
            }
        }
        private void SetBaseLayersTapGestureRecognizer_Tapped(object sender, TappedEventArgs e)
        {
            OpenPanel<BaseLayerView>();
        }

        private void TrackButton_Clicked(object sender, EventArgs e)
        {
            OpenOrClosePanel<TrackView>();
        }

        private void TrackService_CurrentChanged(object sender, EventArgs e)
        {
            if (TrackService.Current == null)
            {
                ClosePanel<TrackingBar>();
            }
            else
            {
                OpenPanel<TrackingBar>();
            }
        }

        private async void ZoomToLayerButton_Click(object sender, EventArgs e)
        {
            var layers = MainMapView.Current.Layers.Where(p => p.LayerVisible).ToDictionary(p => p.Name);
            if (layers.Count != 0)
            {
                List<PopupMenuItem> items = [new PopupMenuItem("全部")];
                foreach (var name in layers.Keys)
                {
                    items.Add(new PopupMenuItem(name));
                }
                var result = await MenuService.Instance.ShowMenuAsync(sender as View, items, "缩放到图层");
                if (result >= 0)
                {
                    Envelope extent = null;
                    var handle = ProgressPopup.Show("正在查找范围");
                    try
                    {
                        if (result > 0)
                        {
                            var name = items[result].Text;
                            var layer = layers[name];
                            extent = await (layer as IMapLayerInfo).QueryExtentAsync(new QueryParameters());
                        }
                        else
                        {
                            EnvelopeBuilder eb = new EnvelopeBuilder(SpatialReferences.Wgs84);
                            foreach (var layer2 in layers.Values)
                            {
                                var tempExtent = await (layer2 as IMapLayerInfo).QueryExtentAsync(new QueryParameters());
                                eb.UnionOf(tempExtent);
                            }
                            extent = eb.ToGeometry();
                        }
                        handle.Close();
                        await MainMapView.Current.ZoomToGeometryAsync(extent);
                    }
                    catch (Exception ex)
                    {
                        handle.Close();
                        await DisplayAlert("错误", ex.Message, "确定");
                    }
                }
            }
        }


#if DEBUG
        class DebugListener(ObservableCollection<string> items) : TraceListener
        {
            private readonly ObservableCollection<string> items = items;

            public override void Write(string message)
            {
                if (items.Count > 0)
                {
                    items[^1] = items[^1] + message;
                }
                else
                {
                    WriteLine(message);
                }
            }

            public override void WriteLine(string message)
            {
                MainThread.BeginInvokeOnMainThread(() =>
                {
                    items.Add($"{DateTime.Now:mm:ss} {message}");
                });
            }
        }
#endif
    }

}
