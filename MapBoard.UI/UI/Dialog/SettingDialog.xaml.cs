using iNKORE.UI.WPF.Modern.Controls;
using MapBoard.IO;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using MapBoard.Util;
using MapBoard.Wpf.Program;
using Microsoft.Win32;
using Newtonsoft.Json;
using System;
using System.ComponentModel;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using CommonDialog = MapBoard.Wpf.CommonDialog.CommonDialog;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 设置对话框。状态与业务动作在 <see cref="SettingDialogViewModel"/>；
    /// 这里只留窗口/控件相关的部分：文件选择框的 owner、文件关联的注册表读写、数据目录切换、
    /// 默认底图菜单的构建，以及关闭时的窗口操作。
    /// </summary>
    public partial class SettingDialog : DialogWindowBase
    {
        /// <summary>
        /// GPX格式的ID
        /// </summary>
        private const string gpxID = "MapBoard_gpx";

        /// <summary>
        /// 地图画板地图包格式的ID
        /// </summary>
        private const string MbmpkgID = "MapBoard_mbmpkg";

        /// <summary>
        /// 创建设置对话框。构造签名保持不变（主窗口与侧栏都按这个签名调）。
        /// </summary>
        /// <param name="owner">宿主窗口。</param>
        /// <param name="layers">当前工程的图层集合（「立即备份」用）。</param>
        /// <param name="tabIndex">初始选中的页签。</param>
        public SettingDialog(
            Window owner,
            MapLayerCollection layers,
            int tabIndex,
            IFolderPaths folderPaths,
            IBaseLayerService baseLayerService,
            ITileCacheService tileCacheService,
            INavigator navigator,
            IDialogService dialogService,
            ILoggerAdapter logger,
            ISettingsService settings,
            DialogFactory dialogFactory) : base(owner)
        {
            Layers = layers;
            this.folderPaths = folderPaths ?? throw new ArgumentNullException(nameof(folderPaths));
            this.dialogFactory = dialogFactory ?? throw new ArgumentNullException(nameof(dialogFactory));

            // 文件关联的当前状态读注册表，属于平台侧；VM 只接收初值与后续的勾选变化
            bool gpxAssociated = FileFormatAssociationUtility.IsAssociated("gpx", gpxID);
            bool mbmpkgAssociated = FileFormatAssociationUtility.IsAssociated("mbmpkg", MbmpkgID);

            ViewModel = new SettingDialogViewModel(
                baseLayerService ?? throw new ArgumentNullException(nameof(baseLayerService)),
                tileCacheService ?? throw new ArgumentNullException(nameof(tileCacheService)),
                navigator ?? throw new ArgumentNullException(nameof(navigator)),
                dialogService ?? throw new ArgumentNullException(nameof(dialogService)),
                logger,
                folderPaths: folderPaths,
                formatGpxAssociated: gpxAssociated,
                formatMbmpkgAssociated: mbmpkgAssociated)
            {
                Settings = settings ?? throw new ArgumentNullException(nameof(settings)),
            };
            ViewModel.GpxAssociationChanged += (s, associated) =>
                SetFileAssociation("gpx", gpxID, "GPS轨迹文件", associated);
            ViewModel.MbmpkgAssociationChanged += (s, associated) =>
                SetFileAssociation("mbmpkg", MbmpkgID, "地图画板地图包", associated);

            // DataContext 必须在 InitializeComponent 之前设好，否则 XAML 里的 {Binding Settings.Xxx} 会先对着窗口自身求解一次
            DataContext = ViewModel;
            InitializeComponent();

            // 底图面板是 XAML 实例化的：先注入它自己的依赖，再把它交给 ViewModel 接管
            baseLayers.Initialize(baseLayerService, settings);

            // 底图列表控件自己建了一份 ViewModel；设置页的增删、选中与「应用并重启」必须操作同一份集合，
            // 否则界面上改的列表与写回设置的列表是两份
            ViewModel.AttachBaseLayers(baseLayers.ViewModel);

            cbbCoords.ItemsSource = Enum.GetValues(typeof(CoordinateSystem)).Cast<CoordinateSystem>();
            tab.SelectedIndex = tabIndex;

            var helper = new DesktopBridge.Helpers();
            if (helper.IsRunningAsUwp())
            {
                grpFilePath.Visibility = Visibility.Collapsed;
            }
        }

        /// <summary>
        /// 设置对话框的状态与业务动作。
        /// </summary>
        public SettingDialogViewModel ViewModel { get; }

        /// <summary>
        /// 所有图层
        /// </summary>
        public MapLayerCollection Layers { get; }

        /// <summary>
        /// 目录集合（备份目录与便携模式标记用）。
        /// </summary>
        private readonly IFolderPaths folderPaths;

        /// <summary>
        /// 对话框工厂（本页要打开“添加 WMS/WMTS 底图”对话框）。
        /// </summary>
        private readonly DialogFactory dialogFactory;

        /// <summary>
        /// 点击新增底图图层按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="args"></param>
        private void AddButton_Click(SplitButton sender, SplitButtonClickEventArgs args)
        {
            AddAndSelect(new BaseLayerInfo(BaseLayerType.WebTiledLayer, ""));
        }

        /// <summary>
        /// 点击新增文件按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void AddFileButton_Click(object sender, RoutedEventArgs e)
        {
            var dialog = new OpenFileDialog()
                .AddFilter("JPEG图片", "jpg,jpeg")
                .AddFilter("PNG图片", "png")
                .AddFilter("BMP图片", "bmp")
                .AddFilter("TIFF图片", "tif,tiff")
                .AddFilter("Shapefile矢量图", "shp")
                .AddFilter("TilePackage切片包", "tpk")
                .AddAllFilesFilter();

            string path = dialog.GetPath(this);
            if (path != null)
            {
                var layerInfo = Path.GetExtension(path) switch
                {
                    ".shp" => new BaseLayerInfo(BaseLayerType.ShapefileLayer, path),
                    ".tpk" => new BaseLayerInfo(BaseLayerType.TpkLayer, path),
                    _ => new BaseLayerInfo(BaseLayerType.RasterLayer, path),
                };
                AddAndSelect(layerInfo);
            }
        }

        /// <summary>
        /// 点击新增WMS图层按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void AddWmsButton_Click(object sender, RoutedEventArgs e)
        {
            var dialog = dialogFactory.Create<AddWmsLayerDialog>(BaseLayerType.WmsLayer);
            if (await dialog.ShowAsync() == ContentDialogResult.Primary)
            {
                BaseLayerInfo layerInfo = new BaseLayerInfo(BaseLayerType.WmsLayer, $"{dialog.ViewModel.Url}|{dialog.ViewModel.WmsLayerName}");
                AddAndSelect(layerInfo);
            }
        }

        /// <summary>
        /// 点击新增WMTS图层按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void AddWmtsButton_Click(object sender, RoutedEventArgs e)
        {
            var dialog = dialogFactory.Create<AddWmsLayerDialog>(BaseLayerType.WmtsLayer);
            if (await dialog.ShowAsync() == ContentDialogResult.Primary)
            {
                BaseLayerInfo layerInfo = new BaseLayerInfo(BaseLayerType.WmtsLayer, $"{dialog.ViewModel.Url}|{dialog.ViewModel.WmsLayerName}");
                AddAndSelect(layerInfo);
            }
        }

        /// <summary>
        /// 单击网络服务API的重启按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void ApiRestartButton_Click(object sender, RoutedEventArgs e)
        {
            await RestartAsync();
        }

        /// <summary>
        /// 点击备份按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void BackupButton_Click(object sender, RoutedEventArgs e)
        {
            if (sender is not Button button)
            {
                return;
            }
            button.IsEnabled = false;
            ViewModel.BeginBackup();
            try
            {
                await Package.BackupAsync(Layers, ViewModel.Settings.MaxBackupCount, folderPaths);
            }
            catch (Exception ex)
            {
                App.Log.Error("备份失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "备份失败");
            }
            finally
            {
                ViewModel.RefreshBackupCount();
                button.IsEnabled = true;
                ViewModel.EndBackup();
            }
        }

        /// <summary>
        /// 单击删除底图缓存按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void DeleteAllBasemapCachesButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.ClearCachesAsync();
        }

        /// <summary>
        /// 点击删除底图按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void DeleteButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.RemoveSelectedBaseLayers();
        }

        /// <summary>
        /// 对话框窗口关闭
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void DialogWindowBase_Closing(object sender, CancelEventArgs e)
        {
            if (!ViewModel.OnWindowClosing())
            {
                e.Cancel = true;
            }
        }

        /// <summary>
        /// 点击导出设置按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void ExportButton_Click(object sender, RoutedEventArgs e)
        {
            var dialog = new SaveFileDialog();
            dialog.AddFilter("MapBoard配置文件", "mbconfig");
            dialog.AddExtension = true;
            dialog.FileName = "地图画板配置";
            string path = dialog.GetPath(this);
            if (path != null)
            {
                ViewModel.Settings.Save(path);
            }
        }

        /// <summary>
        /// 点击导入设置按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void ImportButton_Click(object sender, RoutedEventArgs e)
        {
            var dialog = new OpenFileDialog();
            dialog.AddFilter("MapBoard配置文件", "mbconfig");
            dialog.FileName = "地图画板配置";
            string path = dialog.GetPath(this);
            if (path != null)
            {
                try
                {
                    ViewModel.Settings.LoadFrom(path);
                    await CommonDialog.ShowOkDialogAsync("导入成功", "导入成功，部分配置重启应用后应用");
                }
                catch (Exception ex)
                {
                    App.Log.Error("加载配置文件失败", ex);
                    await CommonDialog.ShowErrorDialogAsync(ex, "加载配置文件失败");
                }
            }
        }

        /// <summary>
        /// 点击底图确定按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void OkButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.ApplyBaseLayers();
            await RestartAsync();
        }

        /// <summary>
        /// 点击打开备份目录按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void OpenBackupFolderButton_Click(object sender, RoutedEventArgs e)
        {
            await IOUtility.TryOpenInShellAsync(folderPaths.BackupPath);
        }

        /// <summary>
        /// 点击数据目录按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void RbtnDataPath_Click(object sender, RoutedEventArgs e)
        {
            string appPath = FzLib.Application.ApplicationInfo.ProgramDirectoryPath;
            try
            {
                if (File.Exists(Path.Combine(appPath, DesktopFolderPaths.ConfigHere)))
                {
                    File.Delete(Path.Combine(appPath, DesktopFolderPaths.ConfigHere));
                }
                if (File.Exists(Path.Combine(appPath, DesktopFolderPaths.ConfigUp)))
                {
                    File.Delete(Path.Combine(appPath, DesktopFolderPaths.ConfigUp));
                }
                if (rbtnHere.IsChecked.Value)
                {
                    await File.WriteAllTextAsync(Path.Combine(appPath, DesktopFolderPaths.ConfigHere), "");
                }
                else if (rbtnUp.IsChecked.Value)
                {
                    await File.WriteAllTextAsync(Path.Combine(appPath, DesktopFolderPaths.ConfigUp), "");
                }
                await CommonDialog.ShowOkDialogAsync("修改数据位置", "将在重启后生效");
            }
            catch (Exception ex)
            {
                App.Log.Error("修改数据位置失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "修改数据位置失败");
            }
        }

        /// <summary>
        /// 点击水印选择框按钮
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void WatermarkCheckBox_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.RefreshWatermark();
        }

        /// <summary>
        /// 窗口启动
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private async void Window_Loaded(object sender, RoutedEventArgs e)
        {
            string appPath = FzLib.Application.ApplicationInfo.ProgramDirectoryPath;
            if (File.Exists(Path.Combine(appPath, DesktopFolderPaths.ConfigHere)))
            {
                rbtnHere.IsChecked = true;
            }
            else if (File.Exists(Path.Combine(appPath, DesktopFolderPaths.ConfigUp)))
            {
                rbtnUp.IsChecked = true;
            }
            else
            {
                rbtnAppData.IsChecked = true;
            }
            try
            {
                var defaultBasemapLayers = GeoViewHelper.GetDefaultBaseLayers();
                if (defaultBasemapLayers.Any())
                {
                    var menu = btnAddBasemapLayer.Flyout as MenuFlyout;
                    menu.Items.Add(new Separator());
                    foreach (var layer in defaultBasemapLayers)
                    {
                        var menuItem = new MenuItem()
                        {
                            Header = layer.Name,
                        };
                        menuItem.Click += (s, e) =>
                        {
                            ViewModel.AddBaseLayer(layer);
                        };
                        menu.Items.Add(menuItem);
                    }
                }
            }
            catch (Exception ex)
            {
                Activate();
                await CommonDialog.ShowErrorDialogAsync(ex, "获取默认底图失败");
            }
        }

        private async void ImportCachesButton_Click(object sender, RoutedEventArgs e)
        {
            var dialog = new OpenFileDialog();
            dialog.AddFilter("SQLite数据库", "db");
            string path = dialog.GetPath(this);
            if (path == null)
            {
                return;
            }
            // 先把窗口带回前台再导入：出错时的 ContentDialog 以本窗口为宿主，窗口不在前台就看不见（B9 复核）
            Activate();
            await ViewModel.ImportCachesAsync(path);
        }

        /// <summary>
        /// 添加底图并选中、滚动到它。选中由 ViewModel 负责，滚动只能由控件完成。
        /// </summary>
        private void AddAndSelect(BaseLayerInfo layerInfo)
        {
            ViewModel.AddBaseLayer(layerInfo);
            ViewModel.BaseLayers.SelectedItem = layerInfo;
            baseLayers.ScrollIntoView(layerInfo);
        }

        /// <summary>
        /// 「应用并重启」：设置已由 ViewModel 落盘，这里只负责把窗口交给导航器，
        /// 并在（导航器关掉所有窗口之后）确保本对话框已关闭。
        /// </summary>
        private async Task RestartAsync()
        {
            await ViewModel.RestartAsync();
            if (!IsClosed)
            {
                Close();
            }
        }

        /// <summary>
        /// 写/删文件关联。注册表操作属于平台侧，留在视图。
        /// </summary>
        private static void SetFileAssociation(string extension, string id, string description, bool associated)
        {
            if (associated)
            {
                FileFormatAssociationUtility.SetAssociation(extension, id, description, Path.Combine(FzLib.Application.ApplicationInfo.ProgramDirectoryPath, "res", "icon.ico"));
            }
            else
            {
                FileFormatAssociationUtility.DeleteAssociation(extension, id);
            }
        }
    }
}
