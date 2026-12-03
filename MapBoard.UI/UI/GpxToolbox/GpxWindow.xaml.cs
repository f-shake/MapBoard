using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using Esri.ArcGISRuntime.UI;
using FzLib.Programming;
using MapBoard.IO;
using MapBoard.IO.Formats.Gps;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Gpx;
using MapBoard.UI.Services;
using MapBoard.Util;
using MapBoard.Wpf;
using MapBoard.Wpf.Controls;
using MapBoard.Wpf.Dialog;
using Microsoft.Win32;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using CommonDialog = MapBoard.Wpf.CommonDialog.CommonDialog;
using Envelope = Esri.ArcGISRuntime.Geometry.Envelope;

namespace MapBoard.UI.GpxToolbox
{
    /// <summary>
    /// GPX工具箱。左栏数据在 <see cref="GpxWindowViewModel"/>；
    /// 地图呈现、拖放、右键菜单、截图与 Teardown 留在这里（D6）。
    /// </summary>
    public partial class GpxWindow : MainWindowBase
    {
        private readonly IFolderPaths folderPaths;
        private readonly IMapViewRegistry mapViewRegistry;

        /// <summary>
        /// 构造函数。依赖由组合根的容器解析注入（B11.1 起不再经静态服务定位）。
        /// </summary>
        public GpxWindow(ILoggerAdapter logger, IDialogService dialogService, ISettingsService settings, IFolderPaths folderPaths, IMapViewRegistry mapViewRegistry, MapViewPanelServices panelServices)
        {
            this.folderPaths = folderPaths ?? throw new ArgumentNullException(nameof(folderPaths));
            this.mapViewRegistry = mapViewRegistry ?? throw new ArgumentNullException(nameof(mapViewRegistry));
            Settings = settings ?? throw new ArgumentNullException(nameof(settings));
            ViewModel = new GpxWindowViewModel(logger, dialogService ?? throw new ArgumentNullException(nameof(dialogService)));
            InitializeComponent();
            arcMap.Settings = Settings;
            arcMap.MapViewRegistry = mapViewRegistry;
            if (panelServices == null)
            {
                throw new ArgumentNullException(nameof(panelServices));
            }
            DataContext = ViewModel;
            arcMap.Tracks = ViewModel.Tracks;
            ListViewHelper<TrackInfo> lvwHelper = new ListViewHelper<TrackInfo>(lvwFiles);
            lvwHelper.EnableDragAndDropItem();
            mapInfo.Initialize(arcMap, panelServices);
            ViewModel.TrackSelectionChanged += ViewModel_TrackSelectionChanged;
        }

        /// <summary>
        /// 窗口的状态。
        /// </summary>
        public GpxWindowViewModel ViewModel { get; }

        /// <summary>
        /// 启动后需要加载的文件。
        /// </summary>
        public IList<string> LoadFiles
        {
            get => ViewModel.LoadFiles;
            set => ViewModel.LoadFiles = value;
        }

        /// <summary>
        /// 加载 GPX 文件（地图部分留在这里）。
        /// </summary>
        public async Task LoadGpxFilesAsync(IList<string> files)
        {
            await DoAsync(async args =>
            {
                bool result = await arcMap.LoadFilesAsync(files, i =>
                {
                    args.SetMessage($"{i} / {files.Count}");
                });
                if (!result)
                {
                    await CommonDialog.ShowErrorDialogAsync("部分GPX加载失败");
                }
            }, "正在加载轨迹");
        }

        /// <summary>
        /// 初始化
        /// </summary>
        protected override async Task InitializeAsync()
        {
            if (LoadFiles != null)
            {
                await LoadGpxFilesAsync(LoadFiles);
            }
            else
            {
                IReadOnlyList<string> files = await ViewModel.LoadHistoryAsync(folderPaths.TrackHistoryPath);
                if (files.Count > 0)
                {
                    await LoadGpxFilesAsync(files.ToList());
                }
            }
        }

        /// <summary>
        /// GPX加载完成
        /// </summary>
        private void GpxLoaded(object sender, GpxMapView.GpxLoadedEventArgs e)
        {
            if (e.Track.Count > 0)
            {
                lvwFiles.SelectedItem = e.Track[^1];
            }
        }

        /// <summary>
        /// 选中轨迹变化：切换显示样式、同步到地图、缩放并重算速度。
        /// </summary>
        private async void ViewModel_TrackSelectionChanged(object sender, EventArgs e)
        {
            try
            {
                arcMap.SelectedTrack?.UpdateTrackDisplay(TrackInfo.TrackSelectionDisplay.SimpleLine);
                if (ViewModel.GpxTrack == null)
                {
                    arcMap.SelectedTrack = null;
                    return;
                }
                ViewModel.GpxTrack.UpdateTrackDisplay(TrackInfo.TrackSelectionDisplay.ColoredLine);
                arcMap.SelectedTrack = ViewModel.GpxTrack;
                await Task.WhenAll(ZoomToTrackAsync(), ViewModel.UpdateSpeedsAsync(ViewModel.GpxTrack));
            }
            catch (Exception ex)
            {
                App.Log.Error("选择Gpx文件时出现错误", ex);
            }
        }

        private async void Window_Closing(object sender, CancelEventArgs e)
        {
            await ViewModel.SaveHistoryAsync(folderPaths.TrackHistoryPath);
            ViewModel.ClearTracks();
            // GPX 窗口可以反复开关，必须主动拆解，否则每次都会留下一个被事件链钉住的地图视图（B7）
            arcMap.Teardown();
        }

        #region 轨迹操作

        /// <summary>
        /// 单击识别所有轨迹按钮
        /// </summary>
        private void IdentifyAllButton_Click(object sender, RoutedEventArgs e)
        {
            arcMap.MapTapMode = GpxMapView.MapTapModes.AllLayers;
            Cursor = Cursor == Cursors.Help ? Cursors.Arrow : Cursors.Help;
        }

        /// <summary>
        /// 单击识别轨迹中的点按钮
        /// </summary>
        private void IdentifyButton_Click(object sender, RoutedEventArgs e)
        {
            arcMap.MapTapMode = GpxMapView.MapTapModes.SelectedLayer;
            Cursor = Cursor == Cursors.Help ? Cursors.Arrow : Cursors.Help;
        }

        /// <summary>
        /// 单击打开文件按钮
        /// </summary>
        private async void OpenFilesButton_Click(object sender, RoutedEventArgs e)
        {
            OpenFileDialog dialog = new OpenFileDialog();
            dialog.AddFilter("GPX轨迹文件", "gpx");
            string[] files = dialog.GetPaths(this);
            if (files != null)
            {
                await LoadGpxFilesAsync(files);
            }
        }

        /// <summary>
        /// 单击操作按钮
        /// </summary>
        private void OperationButton_Click(object sender, RoutedEventArgs e)
        {
            MenuItem menuSpeed = new MenuItem() { Header = "计算速度" };
            menuSpeed.Click += SpeedButton_Click;

            ContextMenu menu = new ContextMenu()
            {
                PlacementTarget = sender as FrameworkElement,
                Placement = PlacementMode.Top,
                Items = { menuSpeed },
                IsOpen = true,
            };
        }

        private async void ReloadTrack()
        {
            arcMap.LoadTrack(ViewModel.GpxTrack, true);
            await ViewModel.UpdateSpeedsAsync(ViewModel.GpxTrack);
        }

        /// <summary>
        /// 单击保存按钮
        /// </summary>
        private async void SaveFileButton_Click(object sender, RoutedEventArgs e)
        {
            SaveFileDialog dialog = new SaveFileDialog()
                .AddFilter("GPX轨迹文件", "gpx")
                .AddFilter("截图", "png");
            dialog.AddExtension = true;
            dialog.FileName = ViewModel.GpxTrack.Gpx.Name;
            string path = dialog.GetPath(this);
            if (path != null)
            {
                try
                {
                    if (path.EndsWith(".gpx"))
                    {
                        await ViewModel.ExportGpxAsync(ViewModel.GpxTrack, path);
                    }
                    else if (path.EndsWith(".png"))
                    {
                        // 只导出地图本身（图表已移除），水印裁切由运行时统一处理
                        using Bitmap bitmap = await arcMap.GetImageAsync(GeoViewHelper.GetWatermarkThickness(Settings));
                        bitmap.Save(path);
                    }
                    else
                    {
                        throw new Exception("未知导出类型");
                    }
                    SnakeBar.Show("导出成功");
                }
                catch (Exception ex)
                {
                    App.Log.Error("导出失败", ex);
                    await CommonDialog.ShowErrorDialogAsync(ex, "导出失败");
                }
            }
        }

        /// <summary>
        /// 单击计算速度按钮
        /// </summary>
        private async void SpeedButton_Click(object sender, RoutedEventArgs e)
        {
            int? num = await CommonDialog.ShowIntInputDialogAsync("请选择单边采样率");
            if (num.HasValue && ViewModel.GpxTrack != null)
            {
                foreach (GpxPoint item in ViewModel.GpxTrack.Points)
                {
                    item.Speed = ViewModel.ComputeSpeed(ViewModel.GpxTrack, item, num.Value);
                }
            }

            var source = grdPoints.ItemsSource;
            grdPoints.ItemsSource = null;
            grdPoints.ItemsSource = source;
        }

        /// <summary>
        /// 单击缩放到轨迹按钮
        /// </summary>
        private Task ZoomToTrackAsync(int time = 500)
        {
            if (time <= 0)
            {
                time = 0;
            }
            return arcMap.SetViewpointAsync(new Viewpoint(ViewModel.GpxTrack.Points.GetExtent()), TimeSpan.FromMilliseconds(time));
        }
        #endregion 左下角按钮

        #region 文件操作

        /// <summary>
        /// 文件拖放，加载文件
        /// </summary>
        protected override async void OnDrop(DragEventArgs e)
        {
            base.OnDrop(e);
            if (e.Data.GetData(DataFormats.FileDrop) is not string[] files || files.Length == 0)
            {
                return;
            }

            List<string> fileList = new List<string>();
            foreach (string file in files)
            {
                if (File.Exists(file))
                {
                    fileList.Add(file);
                }
                else if (Directory.Exists(file))
                {
                    fileList.AddRange(Directory.EnumerateFiles(file, "*.gpx", SearchOption.AllDirectories));
                }
            }
            bool yes = true;
            if (fileList.Count > 10)
            {
                this.GetWindow().Activate();
                yes = await CommonDialog.ShowYesNoDialogAsync("导入文件较多，是否确定导入？", $"将导入{fileList.Count}个文件");
            }
            if (yes)
            {
                await LoadGpxFilesAsync(fileList);
            }
        }

        /// <summary>
        /// 单击清除轨迹按钮
        /// </summary>
        private void ClearFileListButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.ClearTracks();
        }

        /// <summary>
        /// 选择的的文件改变
        /// </summary>
        private void File_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            try
            {
                ViewModel.GpxTrack = lvwFiles.SelectedItems.Count > 1
                    ? null
                    : lvwFiles.SelectedItem as TrackInfo;
            }
            catch (Exception ex)
            {
                App.Log.Error("选择Gpx文件时出现错误", ex);
            }
        }

        /// <summary>
        /// 右键文件菜单项
        /// </summary>
        private void FilesList_PreviewMouseRightButtonDown(object sender, MouseButtonEventArgs e)
        {
            ContextMenu menu = new ContextMenu
            {
                PlacementTarget = sender as UIElement
            };

            if (lvwFiles.SelectedItems.Count > 0)
            {
                MenuItem menuRemove = new MenuItem() { Header = "移除" };
                menuRemove.Click += (s, e) => RemoveSelectedGpxs();
                menu.Items.Add(menuRemove);

                if (lvwFiles.SelectedItems.Count > 1)
                {
                    MenuItem menuLink = new MenuItem() { Header = "连接" };
                    menuLink.Click += LinkTrackMenu_Click;
                    menu.Items.Add(menuLink);
                }
                if (ViewModel.GpxTrack != null)
                {
                    MenuItem menuZoom = new MenuItem() { Header = "缩放到轨迹" };
                    menuZoom.Click += async (s, e) => await ZoomToTrackAsync();
                    menu.Items.Add(menuZoom);
                }
                menu.IsOpen = true;
            }
        }

        /// <summary>
        /// 单击连接轨迹菜单项
        /// </summary>
        private async void LinkTrackMenu_Click(object sender, RoutedEventArgs e)
        {
            TrackInfo[] tracks = ViewModel.MergeTracks(lvwFiles.SelectedItems.Cast<TrackInfo>());
            if (tracks.Length <= 1)
            {
                SnakeBar.ShowError("至少要2个轨迹才能进行连接操作");
                return;
            }

            SaveFileDialog dialog = new SaveFileDialog();
            dialog.AddFilter("GPX轨迹文件", "gpx");
            dialog.FileName = tracks[0].FileName + " - 连接.gpx";
            string filePath = dialog.GetPath(this);

            if (filePath != null)
            {
                ViewModel.LinkTracks(tracks, filePath);
                await arcMap.LoadGpxAsync(filePath, true);
            }
        }

        /// <summary>
        /// 选择文件后单击Delete按钮
        /// </summary>
        private void ListViewItemPreviewDeleteKeyDown(object sender, KeyEventArgs e)
        {
            if (e == null || e.Key == Key.Delete)
            {
                RemoveSelectedGpxs();
            }
        }

        /// <summary>
        /// 移除选中的GPX
        /// </summary>
        private void RemoveSelectedGpxs()
        {
            lvwFiles.SelectionChanged -= File_SelectionChanged;
            ViewModel.RemoveTracks(lvwFiles.SelectedItems.Cast<TrackInfo>());
            lvwFiles.SelectionChanged += File_SelectionChanged;
            File_SelectionChanged(null, null);
        }
        #endregion 文件操作

        #region 轨迹点

        /// <summary>
        /// 单击地图，可以将选中的点移动到鼠标位置
        /// </summary>
        private void ArcMapTapped(object sender, Esri.ArcGISRuntime.UI.Controls.GeoViewInputEventArgs e)
        {
            if (arcMap.MapTapMode == GpxMapView.MapTapModes.None && lvwFiles.SelectedItem != null
                && grdPoints.SelectedItems.Count == 1)
            {
                GpxPoint point = grdPoints.SelectedItem as GpxPoint;
                GraphicsOverlay overlay = arcMap.TapOverlay;
                if (overlay == null || !arcMap.GraphicsOverlays.Contains(overlay))
                {
                    overlay = arcMap.TapOverlay = new GraphicsOverlay();
                    arcMap.GraphicsOverlays.Add(overlay);
                    overlay.Renderer = new Esri.ArcGISRuntime.Symbology.SimpleRenderer(
                        new Esri.ArcGISRuntime.Symbology.SimpleMarkerSymbol(
                            Esri.ArcGISRuntime.Symbology.SimpleMarkerSymbolStyle.X, System.Drawing.Color.Red, 12));
                }
                while (overlay.Graphics.Count > 0)
                {
                    overlay.Graphics.RemoveAt(overlay.Graphics.Count - 1);
                }
                MapPoint mapPoint = e.Location;
                overlay.Graphics.Add(new Graphic(mapPoint));

                ContextMenu menu = new ContextMenu()
                {
                    Placement = PlacementMode.MousePoint,
                    HorizontalOffset = 20,
                    VerticalOffset = 20,
                };
                MenuItem menuSetToHere = new MenuItem() { Header = "移动点到此" };
                menuSetToHere.Click += (p1, p2) =>
                {
                    mapPoint = new MapPoint(mapPoint.X, mapPoint.Y, point.Z.Value, mapPoint.SpatialReference);
                    mapPoint = mapPoint.ToWgs84();
                    point.X = mapPoint.X;
                    point.Y = mapPoint.Y;
                    while (overlay.Graphics.Count > 0)
                    {
                        overlay.Graphics.RemoveAt(overlay.Graphics.Count - 1);
                    }
                    ReloadTrack();
                };
                menu.Items.Add(menuSetToHere);
                menu.IsOpen = true;
                menu.Closed += (p1, p2) =>
                {
                    while (overlay.Graphics.Count > 0)
                    {
                        overlay.Graphics.RemoveAt(overlay.Graphics.Count - 1);
                    }
                };
            }
        }

        /// <summary>
        /// 单击删除点菜单
        /// </summary>
        private void DeletePointMenu_Click(object sender, RoutedEventArgs e)
        {
            if (ViewModel.GpxTrack == null)
            {
                return;
            }
            ViewModel.DeletePoints(ViewModel.GpxTrack, grdPoints.SelectedItems.Cast<GpxPoint>());
            ReloadTrack();
        }

        /// <summary>
        /// 单击插入点菜单
        /// </summary>
        private void InsertPointButton_Click(object sender, RoutedEventArgs e)
        {
            GpxPoint[] points = grdPoints.SelectedItems.Cast<GpxPoint>().ToArray();
            if (points.Length == 0)
            {
                SnakeBar.ShowError("请先选择一个或多个点");
                return;
            }
            if (points.Length > 1)
            {
                SnakeBar.ShowError("请只选择一个点");
                return;
            }
            bool after = (sender as FrameworkElement).Tag.Equals("After");
            GpxPoint inserted = ViewModel.InsertPoint(ViewModel.GpxTrack, points[0], after);
            if (inserted != null)
            {
                grdPoints.SelectedItem = inserted;
            }
        }

        /// <summary>
        /// 选择了一个地图点
        /// </summary>
        private void MapPointSelected(object sender, GpxMapView.PointSelectedEventArgs e)
        {
            if (arcMap.MapTapMode == GpxMapView.MapTapModes.SelectedLayer)
            {
                if (e.Point == null)
                {
                    return;
                }
                grdPoints.SelectedItem = e.Point;
                grdPoints.ScrollIntoView(e.Point);
            }
            else
            {
                lvwFiles.SelectedItem = e.Track;
                SnakeBar.Show(this, "已跳转到轨迹：" + e.Track.FileName);
            }
            arcMap.MapTapMode = GpxMapView.MapTapModes.None;
            Cursor = Cursors.Arrow;
        }

        /// <summary>
        /// 某个点被选中
        /// </summary>
        private void PointsGrid_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            // 有没有高程与“能否在地图上选中这个点”无关，只排除明显无效的坐标
            if (grdPoints.SelectedItem is GpxPoint point && point.Y != 0)
            {
                arcMap.SelectPoint(point);
            }
            else
            {
                arcMap.UnselectAllPoints();
            }
        }

        /// <summary>
        /// 单击速度菜单
        /// </summary>
        private async void SpeedMenuItemClick(object sender, RoutedEventArgs e)
        {
            if (ViewModel.GpxTrack == null || grdPoints.SelectedItem is not GpxPoint point)
            {
                return;
            }
            int? num = await CommonDialog.ShowIntInputDialogAsync("请选择单边采样率");
            if (num.HasValue)
            {
                double speed = ViewModel.ComputeSpeed(ViewModel.GpxTrack, point, num.Value);
                await CommonDialog.ShowOkDialogAsync("速度为：" + speed.ToString("0.00") + "m/s，" + (3.6 * speed).ToString("0.00") + "km/h");
            }
        }

        #endregion 点菜单
    }
}
