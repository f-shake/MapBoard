using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using Esri.ArcGISRuntime.UI;
using Esri.ArcGISRuntime.UI.Controls;
using Esri.ArcGISRuntime.UI.Editing;
using MapBoard.Wpf;
using MapBoard.Wpf.Dialog;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.IO;
using MapBoard.Presentation.Services;
using MapBoard.UI;
using MapBoard.UI.Services;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Net.Http;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 主地图画板地图
    /// </summary>
    public class MainMapView : MapView, IMapBoardGeoView
    {
        /// <summary>
        /// 画板当前任务。B7 起为实例状态：原来挂在 static 字段上，
        /// 第二个窗口构造完就直接读到上一个窗口留下的值，而事件只在改值的那个实例上抛出。
        /// </summary>
        private BoardTask currentTask = BoardTask.NotReady;

        /// <summary>
        /// 是否已经拆解过（Unloaded 与窗口关闭可能都触发一次）
        /// </summary>
        private bool tornDown;

        /// <summary>
        /// 是否允许旋转
        /// </summary>
        private bool canRotate = true;

        /// <summary>
        /// 鼠标中键按下时起始位置
        /// </summary>
        private Point startPosition = default;

        /// <summary>
        /// 旋转开始角度
        /// </summary>
        private double startRotation = 0;

        /// <summary>
        /// 注入的设置（B11.1 起不再读静态单例）。
        /// </summary>
        private ISettingsService settings;

        public MainMapView()
        {
            Layers = new MapLayerCollection();
            AllowDrop = true;
            IsAttributionTextVisible = false;

            InteractionOptions = new MapViewInteractionOptions()
            {
                IsRotateEnabled = true
            };
        }

        /// <summary>
        /// 画板当前任务改变事件
        /// </summary>
        public event EventHandler<BoardTaskChangedEventArgs> BoardTaskChanged;

        /// <summary>
        /// 底图加载错误
        /// </summary>
        public ItemsOperationErrorCollection BaseMapLoadErrors { get; private set; }

        /// <summary>
        /// 画板当前任务
        /// </summary>
        public BoardTask CurrentTask
        {
            get => currentTask;
            set
            {
                if (currentTask != value)
                {
                    BoardTask oldTask = currentTask;
                    currentTask = value;

                    BoardTaskChanged?.Invoke(null, new BoardTaskChangedEventArgs(oldTask, value));
                }
            }
        }

        /// <summary>
        /// 编辑器相关。B7 起降为程序集内可见——对外统一走 <see cref="Interaction"/>。
        /// </summary>
        internal EditorHelper Editor { get; private set; }

        /// <summary>
        /// 图层
        /// </summary>
        public MapLayerCollection Layers { get; }

        /// <summary>
        /// 地图交互门面（绘制、选择、吸附、定位、POI 叠加）
        /// </summary>
        public IMapInteractionService Interaction { get; private set; }

        /// <summary>
        /// 覆盖层相关。仍对外可见，因为 <see cref="IMapBoardGeoView"/> 契约里就有它（扩展面板靠它画 POI）。
        /// </summary>
        public OverlayHelper Overlay { get; private set; }

        /// <summary>
        /// 选择相关。B7 起降为程序集内可见。
        /// </summary>
        internal SelectionHelper Selection { get; private set; }

        /// <summary>
        /// 目录集合。由宿主窗口在 <see cref="LoadAsync"/> 之前注入；B11.1 起地图视图不再读全局路径。
        /// </summary>
        public IFolderPaths FolderPaths { get; set; }

        /// <summary>
        /// 地图视图注册表。由宿主窗口注入，用于登记/摘除（B11.1 起不再经静态服务定位）。
        /// </summary>
        public IMapViewRegistry MapViewRegistry { get; set; }

        /// <summary>
        /// 设置。由宿主窗口在 <see cref="LoadAsync"/> 之前注入；B11.1 起地图视图不再读静态设置单例。
        /// </summary>
        public ISettingsService Settings
        {
            get => settings;
            set
            {
                if (ReferenceEquals(settings, value))
                {
                    return;
                }
                if (settings != null)
                {
                    settings.PropertyChanged -= Config_PropertyChanged;
                }
                settings = value;
                if (settings != null)
                {
                    settings.PropertyChanged += Config_PropertyChanged;
                    // 原来在构造函数里做：此时还没拿到设置，移到注入后补一次
                    this.SetHideWatermark(settings);
                    SetLocationDisplay();
                }
            }
        }

        /// <summary>
        /// 初始化加载
        /// </summary>
        /// <returns></returns>
        public async Task LoadAsync()
        {
            if (Settings == null)
            {
                throw new InvalidOperationException("地图视图未注入设置");
            }
            BaseMapLoadErrors = await GeoViewHelper.LoadBaseGeoViewAsync(this, Settings.EnableBasemapCache, Settings);
            Map.MaxScale = Settings.MaxScale;
            // 工程配置与数据库都按注入的目录读写；没注入就明确失败，不能悄悄落到别的目录
            Layers.FolderPaths = FolderPaths ?? throw new InvalidOperationException("地图视图未注入目录集合，无法加载工程");
            await Layers.LoadAsync(Map.OperationalLayers);
            Editor = new EditorHelper(this, Settings);
            Selection = new SelectionHelper(this, Settings);
            Overlay = new OverlayHelper(GraphicsOverlays, async p => await this.ZoomToGeometryAsync(p, Settings));
            Selection.CollectionChanged += Selection_CollectionChanged;
            Interaction = new MapInteractionService(this, Editor, Selection, Settings);
            // 订阅要在 UI 线程上挂（原来用 ContinueWith，续体在线程池上给 GeoView 挂事件）；
            // 但恢复上次视野不能在这里 await——它要等地图渲染，会拖住主窗口就绪
            ViewpointChanged += ArcMapView_ViewpointChanged;
            _ = RestoreLastExtentAsync();
            MapViewRegistry?.Register(this);
            Unloaded += MainMapView_Unloaded;
            CurrentTask = BoardTask.Ready;
        }

        /// <summary>
        /// 设置设备位置的显示
        /// </summary>
        public void SetLocationDisplay()
        {
            ISettingsService current = Settings;
            if (current == null)
            {
                return;
            }
            LocationDisplay.ShowLocation = current.ShowLocation;
            LocationDisplay.IsEnabled = current.ShowLocation;
        }


        /// <summary>
        /// 键盘按下事件
        /// </summary>
        /// <param name="e"></param>
        protected override async void OnPreviewKeyDown(KeyEventArgs e)
        {
            base.OnPreviewKeyDown(e);
            IMapInteractionService interaction = Interaction;
            if (interaction == null)
            {
                return;
            }
            switch (e.Key)
            {
                //Delete：移除节点、删除要素
                case Key.Delete when interaction.HasSelectedVertex:
                    interaction.DeleteSelectedVertex();
                    break;

                case Key.Delete when interaction.CurrentTask == BoardTask.Select && Layers.Selected is IMapLayerInfo w:
                    if (!DeleteOperationGate.TryEnter())
                    {
                        break;
                    }
                    try
                    {
                        await (this.GetWindow() as MainWindow).DoAsync(async () =>
                       {
                           await FeatureUtility.DeleteAsync(w, interaction.SelectedFeatures.ToArray());
                           await interaction.ClearSelectionAsync();
                       }, "正在删除", true);
                    }
                    finally
                    {
                        DeleteOperationGate.Exit();
                    }
                    break;

                //空格、回车：开始/结束绘图、选择模式下开始编辑
                case Key.Space:
                case Key.Enter:
                    switch (interaction.CurrentTask)
                    {
                        case BoardTask.Draw:
                            interaction.StopAndSave();
                            break;

                        case BoardTask.Ready
                        when Layers.Selected?.LayerVisible == true
                        && Layers.Selected?.Interaction?.CanEdit == true:
                            await interaction.DrawAsync(Layers.Selected.GeometryType);
                            break;

                        case BoardTask.Select
                        when interaction.SelectedFeatures.Count == 1
                            && Layers.Selected?.LayerVisible == true
                            && Layers.Selected?.CanEdit == true:
                            await interaction.EditSelectedAsync();
                            break;
                    }
                    break;

                //ESC：退出当前状态，返回就绪状态
                case Key.Escape
                when interaction.CurrentTask == BoardTask.Draw:
                    interaction.Cancel();
                    break;

                case Key.Escape
                when interaction.SelectedFeatures.Count > 0:
                    await interaction.ClearSelectionAsync();
                    break;

                //Ctrl Z：撤销
                case Key.Z when Keyboard.Modifiers == ModifierKeys.Control && interaction.CanUndo:
                    interaction.Undo();
                    break;

                //Ctrl SHift Z/Ctrl Y：重做
                case Key.Z when Keyboard.Modifiers == (ModifierKeys.Control | ModifierKeys.Shift) && interaction.CanRedo:
                    interaction.Redo();
                    break;
                case Key.Y when Keyboard.Modifiers == ModifierKeys.Control && interaction.CanRedo:
                    interaction.Redo();
                    break;
            }
        }

        protected override void OnPreviewMouseDoubleClick(MouseButtonEventArgs e)
        {
            base.OnPreviewMouseDoubleClick(e);
            if (e.ChangedButton.HasFlag(MouseButton.Middle))
            {
                SetViewpointRotationAsync(0);
            }
        }

        protected override void OnPreviewMouseDown(MouseButtonEventArgs e)
        {
            base.OnPreviewMouseDown(e);
            if (e.MiddleButton == MouseButtonState.Pressed)
            {
                startRotation = MapRotation;
                startPosition = e.GetPosition(this);
            }
        }

        /// <summary>
        /// 鼠标移动，中键按下时旋转地图
        /// </summary>
        /// <param name="e"></param>
        protected override async void OnPreviewMouseMove(MouseEventArgs e)
        {
            base.OnPreviewMouseMove(e);
            if (e.MiddleButton == MouseButtonState.Pressed && canRotate)
            {
                Point position = e.GetPosition(this);
                double distance = position.X - startPosition.X;
                if (Math.Abs(distance) < 10)
                {
                    return;
                }
                Debug.WriteLine(distance);
                canRotate = false;
                SetViewpointRotationAsync(startRotation + distance / 5);
                await Task.Delay(100);
                canRotate = true;
                //防止旋转过快造成卡顿
            }
        }

        /// <summary>
        /// 视角改变时，保存当前地图位置
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void ArcMapView_ViewpointChanged(object sender, EventArgs e)
        {
            if (Layers != null
                && GetCurrentViewpoint(ViewpointType.BoundingGeometry)?.TargetGeometry is Envelope envelope)
            {
                Layers.MapViewExtentJson = envelope.ToJson();
            }
        }


        /// <summary>
        /// 拆解地图视图：退订事件、释放门面与助手、从注册表摘除。
        /// Unloaded 与窗口关闭都会走到，必须幂等——否则第二次调用会对着已经释放的对象动手。
        /// </summary>
        internal void Teardown()
        {
            if (tornDown)
            {
                return;
            }
            tornDown = true;
            Unloaded -= MainMapView_Unloaded;
            // 关窗要连底图里的瓦片图层一起释放：它们的 10 秒刷盘循环挂着任务自身，
            // 不 Dispose 就会跨窗口一直跑（重开主窗口时尤其明显）
            DisposeBasemapLayers();
            Interaction?.Dispose();
            Interaction = null;
            ViewpointChanged -= ArcMapView_ViewpointChanged;
            if (Selection != null)
            {
                Selection.CollectionChanged -= Selection_CollectionChanged;
            }
            if (settings != null)
            {
                settings.PropertyChanged -= Config_PropertyChanged;
            }
            MapViewRegistry?.Unregister(this);
        }

        private void MainMapView_Unloaded(object sender, RoutedEventArgs e)
        {
            Teardown();
        }

        /// <summary>
        /// 释放底图上所有可释放的图层（瓦片图层的刷盘循环靠它停）。
        /// </summary>
        internal void DisposeBasemapLayers()
        {
            if (Map?.Basemap == null)
            {
                return;
            }
            foreach (Layer layer in Map.Basemap.BaseLayers.ToList())
            {
                (layer as IDisposable)?.Dispose();
            }
        }

        /// <summary>
        /// 恢复上次视野。失败不能拖住启动——所以这里吞掉异常只记日志。
        /// </summary>
        private async Task RestoreLastExtentAsync()
        {
            try
            {
                await this.TryZoomToLastExtent(Settings);
            }
            catch (Exception ex)
            {
                App.Log.Error("恢复上次视野失败", ex);
            }
        }

        private void Config_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(ISettingsService.ShowLocation))
            {
                SetLocationDisplay();
            }
        }


        private void Selection_CollectionChanged(object sender, EventArgs e)
        {
            if (Selection.SelectedFeatures.Count > 0)
            {
                Layer selectionLayer = Selection.SelectedFeatures.First().FeatureTable.Layer;
                if (selectionLayer != Layers.Selected.Layer)
                {
                    Layers.Selected = Layers.FirstOrDefault(p => (p as MapLayerInfo).Layer == selectionLayer) as MapLayerInfo;
                }
            }
        }
    }
}