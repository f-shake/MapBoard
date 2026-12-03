using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Location;
using Esri.ArcGISRuntime.UI;
using Esri.ArcGISRuntime.UI.Controls;
using MapBoard.Mapping;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using MapBoard.UI.Dialog;
using MapBoard.UI.Services;
using MapBoard.Wpf;
using MapBoard.Wpf.CommonDialog;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;

namespace MapBoard.UI
{
    /// <summary>
    /// 地图侧边工具栏。
    /// </summary>
    /// <remarks>
    /// 状态（坐标/比例尺文本、缩放百分比、定位模式与属性）在 <see cref="SidePanelViewModel"/>；
    /// 这里保留四组展开/收起动画、指北针角度、缩放条的鼠标命中测试、子面板初始化与「设置」对话框。
    /// 地图读数的采样按需进行：有请求时启动 50 ms 的 <see cref="DispatcherTimer"/>，队列空即停（D25）。
    /// </remarks>
    public partial class MapViewSidePanel : UserControlBase
    {
        /// <summary>
        /// 刷新合并窗口。与迁移前一致：连续鼠标移动/视角变化时最多每 50 ms 计算一次。
        /// </summary>
        private const double RefreshIntervalMilliseconds = 50;

        private readonly DispatcherTimer refreshTimer;

        /// <summary>
        /// 鼠标位置（已投到 WGS84）。视角变化没有新位置时复用它，与迁移前一致。
        /// </summary>
        private MapPoint location;

        /// <summary>
        /// 挂起的刷新请求携带的鼠标位置；null 表示“沿用上一次的位置”。
        /// </summary>
        private Point? pendingPosition;

        private bool hasPendingScaleUpdate;

        /// <summary>
        /// 挂起的目标比例尺（缩放条拖动产生）。
        /// </summary>
        private double? pendingTargetScale;

        private bool isUnloaded;

        private bool mapEventsAttached;

        private LocationDisplay locationDisplay;

        private LocationDataSource locationDataSource;

        public MapViewSidePanel()
        {
            InitializeComponent();

            refreshTimer = new DispatcherTimer(DispatcherPriority.Normal)
            {
                Interval = TimeSpan.FromMilliseconds(RefreshIntervalMilliseconds),
            };
            refreshTimer.Tick += RefreshTimer_Tick;

            Loaded += SidePanel_Loaded;
            Unloaded += SidePanel_Unloaded;
        }

        /// <summary>
        /// 侧栏的状态。
        /// </summary>
        public SidePanelViewModel ViewModel { get; private set; }

        /// <summary>
        /// 共享依赖集合（由宿主窗口 Initialize 转交，B11.1 起不再读静态服务）。
        /// </summary>
        private MapViewPanelServices services;

        /// <summary>
        /// 地图
        /// </summary>
        public GeoView MapView { get; private set; }

        /// <summary>
        /// 初始化，根据设置显示指定内容
        /// </summary>
        /// <param name="mapView"></param>
        /// <param name="panelServices">共享依赖集合（设置、日志、对话框工厂与扩展服务）。</param>
        public void Initialize(GeoView mapView, MapViewPanelServices panelServices)
        {
            services = panelServices ?? throw new ArgumentNullException(nameof(panelServices));
            // 设置传两次是刻意的：构造参数给 VM 的计算用（MaxScale），基类的 init 属性给 XAML 绑
            // {Binding Settings.ShowSideXxx} 用（ViewModelBase 的约定）。
            ViewModel = new SidePanelViewModel(services.Settings, services.Logger)
            {
                Settings = services.Settings,
            };
            DataContext = ViewModel;
            ViewModel.ScaleRequested += ViewModel_ScaleRequested;
            ViewModel.AutoPanModeRequested += ViewModel_AutoPanModeRequested;

            MapView = mapView;
            AttachMapEvents();
            baseLayers.Initialize(services.BaseLayers, services.Settings);
            searchPanel.Services = services;
            routePanel.Services = services;
            reGeoCodePanel.Services = services;
            searchPanel.Initialize(mapView);
            routePanel.Initialize(mapView);
            reGeoCodePanel.Initialize(mapView);
            if (this.GetWindow().GetType() != typeof(MainWindow))
            {
                btnBaseLayerSetting.Visibility = Visibility.Collapsed;
                btnAPISetting.Visibility = Visibility.Collapsed;
            }
        }

        #region 右下角坐标和比例尺

        /// <summary>
        /// 面板进入可视树：恢复“已卸载”标记并重新挂上地图事件（卸载后再加载时用）。
        /// </summary>
        private void SidePanel_Loaded(object sender, RoutedEventArgs e)
        {
            isUnloaded = false;
            AttachMapEvents();
        }

        /// <summary>
        /// 面板离开可视树：停掉按需定时器、丢弃挂起的请求并退订所有地图事件。
        /// 之后不会再有定时器回调，也不会再收到地图事件。
        /// </summary>

        private void SidePanel_Unloaded(object sender, RoutedEventArgs e)
        {
            isUnloaded = true;
            StopRefreshTimer();
            hasPendingScaleUpdate = false;
            pendingPosition = null;
            pendingTargetScale = null;
            location = null;
            DetachMapEvents();
        }

        /// <summary>
        /// 挂上地图事件。重复调用不会重复订阅（<see cref="Initialize"/> 与 Loaded 都会调它）。
        /// </summary>
        private void AttachMapEvents()
        {
            if (mapEventsAttached || MapView == null)
            {
                return;
            }
            mapEventsAttached = true;

            MapView.ViewpointChanged += MapView_ViewpointChanged;
            MapView.PreviewMouseMove += MapView_PreviewMouseMove;

            if (MapView is MapView mapView)
            {
                locationDisplay = mapView.LocationDisplay;
                if (locationDisplay != null)
                {
                    // B7 漏了这里的退订：LocationDisplay 比侧栏活得久时旧订阅会一直挂着
                    locationDisplay.AutoPanModeChanged += LocationDisplay_AutoPanModeChanged;
                    locationDisplay.LocationChanged += LocationDisplay_LocationChanged;

                    locationDataSource = locationDisplay.DataSource;
                    if (locationDataSource != null)
                    {
                        locationDataSource.StatusChanged += LocationDisplay_StatusChanged;
                        locationDataSource.HeadingChanged += LocationDisplay_HeadingChanged;
                    }
                }
            }
        }

        /// <summary>
        /// 退订所有地图事件。与 <see cref="AttachMapEvents"/> 成对。
        /// </summary>
        private void DetachMapEvents()
        {
            if (!mapEventsAttached)
            {
                return;
            }
            mapEventsAttached = false;

            if (MapView != null)
            {
                MapView.ViewpointChanged -= MapView_ViewpointChanged;
                MapView.PreviewMouseMove -= MapView_PreviewMouseMove;
            }

            if (locationDisplay != null)
            {
                locationDisplay.AutoPanModeChanged -= LocationDisplay_AutoPanModeChanged;
                locationDisplay.LocationChanged -= LocationDisplay_LocationChanged;
            }

            if (locationDataSource != null)
            {
                locationDataSource.StatusChanged -= LocationDisplay_StatusChanged;
                locationDataSource.HeadingChanged -= LocationDisplay_HeadingChanged;
            }

            locationDisplay = null;
            locationDataSource = null;
        }

        /// <summary>
        /// 请求一次坐标/比例尺刷新。同一个 50 ms 窗口内的多次请求只保留最后一次（合并 + 节流）。
        /// </summary>
        private void RequestScaleUpdate(Point? position)
        {
            if (isUnloaded || !TryGetMapView(out _))
            {
                return;
            }
            pendingPosition = position;
            hasPendingScaleUpdate = true;
            StartRefreshTimerIfNeeded();
        }

        /// <summary>
        /// 定时器只在有挂起请求时运行；空闲时它是停的（D25：不再是常驻的 20 Hz 循环）。
        /// </summary>
        private void StartRefreshTimerIfNeeded()
        {
            if (!isUnloaded && !refreshTimer.IsEnabled)
            {
                refreshTimer.Start();
            }
        }

        private void StopRefreshTimer()
        {
            if (refreshTimer.IsEnabled)
            {
                refreshTimer.Stop();
            }
        }

        /// <summary>
        /// 取出挂起的请求并执行。先停表再取：执行期间游标空转不会重复进来，新请求会重新 Start。
        /// </summary>
        private void RefreshTimer_Tick(object sender, EventArgs e)
        {
            refreshTimer.Stop();

            if (isUnloaded)
            {
                return;
            }

            bool hasScaleUpdate = hasPendingScaleUpdate;
            Point? position = pendingPosition;
            double? targetScale = pendingTargetScale;
            hasPendingScaleUpdate = false;
            pendingPosition = null;
            pendingTargetScale = null;

            if (hasScaleUpdate)
            {
                UpdateScaleAndPosition(position);
            }

            if (targetScale.HasValue && MapView is MapView mapView)
            {
                _ = mapView.SetViewpointScaleAsync(targetScale.Value);
            }
        }

        /// <summary>
        /// 视图侧采样地图读数并交给 ViewModel 计算。
        /// </summary>
        /// <param name="position">鼠标位置；null 表示沿用上一次的位置。</param>
        private void UpdateScaleAndPosition(Point? position)
        {
            if (!TryGetMapView(out MapView mapView))
            {
                return;
            }

            if (position.HasValue)
            {
                location = mapView.ScreenToLocation(position.Value);
            }

            double? latitude = null;
            double? longitude = null;
            if (location != null)
            {
                if (GeometryEngine.Project(location, SpatialReferences.Wgs84) is MapPoint projected)
                {
                    location = projected;
                    latitude = projected.Y;
                    longitude = projected.X;
                }
            }

            ViewModel.UpdateScale(new MapScaleInputs(
                mapView.MapScale,
                mapView.UnitsPerPixel,
                ActualWidth,
                latitude,
                longitude,
                sldScale.IsMouseOver));
        }

        /// <summary>
        /// 取一个可用的地图视图。比例尺计算要求视图已加载、地图已创建。
        /// </summary>
        private bool TryGetMapView(out MapView view)
        {
            view = MapView as MapView;
            return IsLoaded && view != null && view.Map != null;
        }

        /// <summary>
        /// 鼠标位置改变，通知需要改变位置
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void MapView_PreviewMouseMove(object sender, MouseEventArgs e)
        {
            if (MapView != null && MapView.IsLoaded && MapView.IsMouseOver)
            {
                RequestScaleUpdate(e.GetPosition(MapView));
            }
        }

        /// <summary>
        /// 地图视角改变，通知需要更新缩放和位置
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void MapView_ViewpointChanged(object sender, EventArgs e)
        {
            if (MapView is MapView mapView)
            {
                if (vbxRotate.RenderTransform is RotateTransform rotateTransform)
                {
                    rotateTransform.Angle = -mapView.MapRotation;
                }
                if (MapView.IsLoaded)
                {
                    RequestScaleUpdate(null);
                }
            }
        }

        /// <summary>
        /// 用户拖动缩放条：把目标比例尺交给定时器合并执行。
        /// </summary>
        private void ViewModel_ScaleRequested(object sender, ScaleRequestedEventArgs e)
        {
            if (isUnloaded)
            {
                return;
            }
            pendingTargetScale = e.TargetScale;
            StartRefreshTimerIfNeeded();
        }

        /// <summary>
        /// 用户切换定位的罗盘模式。
        /// </summary>
        private void ViewModel_AutoPanModeRequested(object sender, int e)
        {
            if (isUnloaded)
            {
                return;
            }
            if (MapView is MapView mapView && mapView.LocationDisplay != null)
            {
                mapView.LocationDisplay.AutoPanMode = (LocationDisplayAutoPanMode)e;
            }
        }

        #endregion 右下角坐标和比例尺

        #region 缩放按钮和缩放条

        /// <summary>
        /// 展开或收拢缩放条
        /// </summary>
        /// <param name="open"></param>
        /// <returns></returns>
        private async Task OpenOrCloseScalePanelAsync(bool open)
        {
            Storyboard storyboard = new Storyboard();
            new DoubleAnimation(open ? 240 : 36, Parameters.AnimationDuration)
                .SetInOutCubicEase()
                .SetStoryboard(HeightProperty, bdScale)
                .AddTo(storyboard);
            new DoubleAnimation(open ? 0 : 1, Parameters.AnimationDuration)
                .SetInOutCubicEase()
                .SetStoryboard(OpacityProperty, tbkScale)
                .AddTo(storyboard);
            new DoubleAnimation(open ? 1 : 0, Parameters.AnimationDuration)
                .SetInOutCubicEase()
                .SetStoryboard(OpacityProperty, grdScale)
                .AddTo(storyboard);
            await storyboard.BeginAsync();
        }

        /// <summary>
        /// 缩放条鼠标移出
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void PanelScale_MouseLeave(object sender, MouseEventArgs e)
        {
            OpenOrCloseScalePanelAsync(false);
        }

        /// <summary>
        /// 缩放按钮鼠标移入
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void ScaleButton_MouseEnter(object sender, MouseEventArgs e)
        {
            OpenOrCloseScalePanelAsync(true);
        }

        /// <summary>
        /// 单击缩放按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        /// <exception cref="NotSupportedException"></exception>
        private async void ZoomInOutButton_Click(object sender, MouseButtonEventArgs e)
        {
            if (MapView is MapView mapView)
            {
                double r = ((sender as FrameworkElement).Tag as string).Equals("1") ? 1.0 / 3 : 3;
                await mapView.SetViewpointScaleAsync(mapView.MapScale * r);
            }
        }

        #endregion 缩放按钮和缩放条

        #region 底图

        /// <summary>
        /// 面板是否展开
        /// </summary>
        private bool isLayerPanelOpened = false;

        /// <summary>
        /// 单击关闭底图面板按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void CloseLayerPanelButton_Click(object sender, RoutedEventArgs e)
        {
            OpenOrCloseLayersPanelAsync(false);
        }

        /// <summary>
        /// 单机底图按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void LayersPanel_PreviewMouseDown(object sender, MouseButtonEventArgs e)
        {
            if (!isLayerPanelOpened)
            {
                OpenOrCloseLayersPanelAsync(true);
            }
        }

        /// <summary>
        /// 展开或收拢底图面板
        /// </summary>
        /// <param name="open"></param>
        /// <returns></returns>
        private async Task OpenOrCloseLayersPanelAsync(bool open)
        {
            isLayerPanelOpened = open;

            Storyboard storyboard = new Storyboard();
            new DoubleAnimation(open ? 360 : 36, Parameters.AnimationDuration)
                   .SetInOutCubicEase()
                   .SetStoryboard(WidthProperty, bdLayers)
                   .AddTo(storyboard);
            new DoubleAnimation(open ? 360 : 36, Parameters.AnimationDuration)
                 .SetInOutCubicEase()
                 .SetStoryboard(HeightProperty, bdLayers)
                 .AddTo(storyboard);
            new DoubleAnimation(open ? 0 : 1, Parameters.AnimationDuration)
                .SetInOutCubicEase()
                .SetStoryboard(OpacityProperty, iconLayers)
                .AddTo(storyboard);
            new DoubleAnimation(open ? 1 : 0, Parameters.AnimationDuration)
                    .SetInOutCubicEase()
                    .SetStoryboard(OpacityProperty, grdLayers)
                    .AddTo(storyboard);

            bdLayers.IsHitTestVisible = false;
            if (open)
            {
                grdLayers.Visibility = Visibility.Visible;
                bdLayers.Cursor = Cursors.Arrow;
                //dgLayers.Focus();
                await storyboard.BeginAsync();
            }
            else
            {
                bdLayers.Cursor = Cursors.Hand;
                await storyboard.BeginAsync();
                grdLayers.Visibility = Visibility.Collapsed;
            }
            bdLayers.IsHitTestVisible = true;
        }

        /// <summary>
        /// 单击底图设置按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void OpenSettingDialogButton_Click(object sender, RoutedEventArgs e)
        {
            if (MapView is MainMapView mapView)
            {
                if (mapView.CurrentTask != BoardTask.Ready)
                {
                    await CommonDialog.ShowErrorDialogAsync("当前模式不可进入设置界面");
                    return;
                }
            }
            int index = int.Parse((sender as FrameworkElement).Tag as string);
            services.DialogFactory.Create<SettingDialog>(this.GetWindow(), (MapView as IMapBoardGeoView).Layers, index).ShowDialog();
        }

        #endregion 底图

        #region 指北针

        /// <summary>
        /// 指北针鼠标单击
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void RotatePanel_PreviewMouseDown(object sender, MouseButtonEventArgs e)
        {
            if (MapView is MapView mapView)
            {
                await mapView.SetViewpointRotationAsync(0);
            }
        }

        #endregion 指北针

        #region 搜索

        /// <summary>
        /// 搜索面板是否展开
        /// </summary>
        private bool isSearchPanelOpened = false;

        /// <summary>
        /// 单击关闭搜索面板按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void CloseSearchPanelButton_Click(object sender, RoutedEventArgs e)
        {
            OpenOrCloseSearchPanelAsync(false);
        }

        /// <summary>
        /// 展开或收拢搜索面板
        /// </summary>
        /// <param name="open"></param>
        /// <returns></returns>
        private async Task OpenOrCloseSearchPanelAsync(bool open)
        {
            if (isSearchPanelOpened && open || !isSearchPanelOpened && !open)
            {
                return;
            }
            bdSearch.IsHitTestVisible = false;
            isSearchPanelOpened = open;
            vwSearchIcon.IsHitTestVisible = !open;
            grdSearchPanel.IsHitTestVisible = open;

            Storyboard storyboard = new Storyboard();
            new DoubleAnimation(open ? 400 : 36, Parameters.AnimationDuration)
                .SetInOutCubicEase()
                .SetStoryboard(HeightProperty, bdSearch)
                .AddTo(storyboard);

            new DoubleAnimation(open ? 360 : 36, Parameters.AnimationDuration)
                           .SetInOutCubicEase()
                            .SetStoryboard(WidthProperty, bdSearch)
                            .AddTo(storyboard);

            new DoubleAnimation(open ? 1 : 0, Parameters.AnimationDuration)
               .SetInOutCubicEase()
                .SetStoryboard(OpacityProperty, grdSearchPanel)
                .AddTo(storyboard);
            new DoubleAnimation(open ? 0 : 1, Parameters.AnimationDuration)
                .SetInOutCubicEase()
                .SetStoryboard(OpacityProperty, vwSearchIcon)
                .AddTo(storyboard);
            await storyboard.BeginAsync();
            bdSearch.IsHitTestVisible = true;
            bdSearch.Cursor = open ? Cursors.Arrow : Cursors.Hand;
        }

        /// <summary>
        /// 单击搜索按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void SearchPanel_PreviewMouseLeftButtonDown(object sender, MouseButtonEventArgs e)
        {
            OpenOrCloseSearchPanelAsync(true);
        }

        #endregion 搜索

        #region 定位

        /// <summary>
        /// 定位面板是否展开
        /// </summary>
        private bool isLocationPanelOpened = false;

        /// <summary>
        /// 是否正在更新位置
        /// </summary>
        private bool isUpdatingLocation = false;

        /// <summary>
        /// 单击关闭位置面板按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void CloseLocationPanelButton_Click(object sender, RoutedEventArgs e)
        {
            if (isLocationPanelOpened)
            {
                OpenOrCloseLocationPanelAsync(false);
            }
        }

        /// <summary>
        /// 单击位置按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void IconLocation_MouseDown(object sender, MouseButtonEventArgs e)
        {
            if (!isLocationPanelOpened)
            {
                OpenOrCloseLocationPanelAsync(true);
            }
        }

        /// <summary>
        /// 初始化位置信息
        /// </summary>
        private void InitializeLocationInfos()
        {
            UpdateLocation();
            if (MapView is MapView mapView)
            {
                ViewModel.PanMode = (int)mapView.LocationDisplay.AutoPanMode;
            }
        }

        /// <summary>
        /// 位置服务的罗盘模式发生改变
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void LocationDisplay_AutoPanModeChanged(object sender, LocationDisplayAutoPanMode e)
        {
            ViewModel.PanMode = (int)e;
        }

        private void LocationDisplay_LocationChanged(object sender, Esri.ArcGISRuntime.Location.Location e)
        {
            UpdateLocation();
        }

        private void LocationDisplay_StatusChanged(object sender, LocationDataSourceStatus e)
        {
            UpdateLocation();
        }

        private void LocationDisplay_HeadingChanged(object sender, double e)
        {
            UpdateLocation();
        }

        /// <summary>
        /// 展开或收拢位置面板
        /// </summary>
        /// <param name="open"></param>
        /// <returns></returns>
        private async Task OpenOrCloseLocationPanelAsync(bool open)
        {
            isLocationPanelOpened = open;

            Storyboard storyboard = new Storyboard();
            new DoubleAnimation(open ? 360 : 36, Parameters.AnimationDuration)
                   .SetInOutCubicEase()
                   .SetStoryboard(WidthProperty, bdLocation)
                   .AddTo(storyboard);
            new DoubleAnimation(open ? 260 : 36, Parameters.AnimationDuration)
                 .SetInOutCubicEase()
                 .SetStoryboard(HeightProperty, bdLocation)
                 .AddTo(storyboard);

            new DoubleAnimation(open ? 0 : 1, Parameters.AnimationDuration)
          .SetInOutCubicEase()
          .SetStoryboard(OpacityProperty, iconLocation)
          .AddTo(storyboard);
            new DoubleAnimation(open ? 1 : 0, Parameters.AnimationDuration)
                    .SetInOutCubicEase()
                    .SetStoryboard(OpacityProperty, grdLocation)
                    .AddTo(storyboard);

            bdLocation.IsHitTestVisible = false;

            if (open)
            {
                InitializeLocationInfos();
                grdLocation.Visibility = Visibility.Visible;
                bdLocation.Cursor = Cursors.Arrow;
                await storyboard.BeginAsync();
            }
            else
            {
                bdLocation.Cursor = Cursors.Hand;
                await storyboard.BeginAsync();
                grdLocation.Visibility = Visibility.Collapsed;
            }
            bdLocation.IsHitTestVisible = true;
        }

        /// <summary>
        /// 更新当前位置。地图的定位对象只能在 UI 线程读，这个事件也都是 UI 线程上来的，
        /// 所以这里直接读、整理成字符串与键值对后交给 ViewModel（ViewModel 不引用 ArcGIS 类型）。
        /// </summary>
        private void UpdateLocation()
        {
            // 面板已经卸载（地图被 Teardown 拆过）时，排队进来的回调不能再读 LocationDisplay/DataSource
            if (isUnloaded)
            {
                return;
            }
            // 定位数据源的状态/朝向事件不保证在 UI 线程触发，而本方法会直接改绑定到 ListView 的
            // ObservableCollection（跨线程改集合会抛 NotSupportedException）。先编组再干活。
            if (!Dispatcher.CheckAccess())
            {
                Dispatcher.InvokeAsync(UpdateLocation);
                return;
            }
            if (!isLocationPanelOpened || isUpdatingLocation)
            {
                return;
            }

            MapView mapView = MapView as MapView;
            if (mapView == null)
            {
                return;
            }

            LocationDisplay display = mapView.LocationDisplay;
            if (display?.DataSource == null)
            {
                return;
            }

            isUpdatingLocation = true;
            try
            {
                ViewModel.ApplyLocationStatus(display.DataSource.Status switch
                {
                    LocationDataSourceStatus.Stopped => "已停止",
                    LocationDataSourceStatus.Starting => "正在定位",
                    LocationDataSourceStatus.Started => "已定位",
                    LocationDataSourceStatus.Stopping => "正在停止",
                    LocationDataSourceStatus.FailedToStart => "定位失败",
                    _ => throw new NotImplementedException()
                });

                List<(string Name, string Value)> newProperties = new List<(string Name, string Value)>();
                Esri.ArcGISRuntime.Location.Location l = display.Location;
                if (l != null)
                {
                    newProperties.Add(("经度", l.Position.X.ToString("0.000000°")));
                    newProperties.Add(("纬度", l.Position.Y.ToString("0.000000°")));
                    newProperties.Add(("水平精度", l.HorizontalAccuracy.ToString("0m")));
                    if (l.Position.Z != 0 && !double.IsNaN(l.VerticalAccuracy))
                    {
                        newProperties.Add(("海拔", l.Position.Z.ToString("0m")));
                        newProperties.Add(("垂直精度", l.VerticalAccuracy.ToString("0m")));
                    }
                }
                if (!double.IsNaN(display.Heading))
                {
                    newProperties.Add(("指向", display.Heading.ToString("0.0°")));
                }
                if (l != null)
                {
                    if (l.Timestamp.HasValue)
                    {
                        newProperties.Add(("定位时间", l.Timestamp.Value.LocalDateTime.ToString()));
                    }
                    newProperties.Add(("过时定位", l.IsLastKnown ? "是" : "否"));

                    if (l.AdditionalSourceProperties.ContainsKey("positionSource"))
                    {
                        newProperties.Add(("来源", l.AdditionalSourceProperties["positionSource"].ToString()));
                    }
                    foreach (var key in l.AdditionalSourceProperties.Keys.Where(p => p != "positionSource"))
                    {
                        object value = l.AdditionalSourceProperties[key];
                        if (value is double d)
                        {
                            value = d.ToString("0.00");
                        }
                        newProperties.Add((key, value.ToString()));
                    }
                }

                ViewModel.ApplyLocationProperties(newProperties);
            }
            finally
            {
                // 迁移前这里若中途抛异常（例如未知的定位状态），标记会永远停在“正在更新”，面板从此不再刷新
                isUpdatingLocation = false;
            }
        }

        #endregion 定位
    }
}
