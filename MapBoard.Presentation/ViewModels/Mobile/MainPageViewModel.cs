using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 主页面（地图外壳）的 ViewModel：菜单业务、测量入口、按图层缩放、崩溃提示、退出流程、浮条可见性。
    /// </summary>
    /// <remarks>
    /// 面板动画、视觉树、屏幕常亮这类平台动作留在视图；这里只做“决定做什么”，不碰控件。
    /// </remarks>
    public sealed class MainPageViewModel : MobileViewModelBase
    {
        private readonly IMobileShell shell;

        private readonly IMobileMapService map;

        private readonly ITrackService track;

        private readonly INavigator navigator;

        private readonly IDialogService dialogs;

        private readonly ILoadingService loading;

        private readonly IMobileSettingsService settings;

        private readonly IMobileStoragePaths paths;

        public MainPageViewModel(
            IMobileShell shell,
            IMobileMapService map,
            ITrackService track,
            INavigator navigator,
            IDialogService dialogs,
            ILoadingService loading,
            IMobileSettingsService settings,
            IMobileStoragePaths paths)
        {
            this.shell = shell ?? throw new ArgumentNullException(nameof(shell));
            this.map = map ?? throw new ArgumentNullException(nameof(map));
            this.track = track ?? throw new ArgumentNullException(nameof(track));
            this.navigator = navigator ?? throw new ArgumentNullException(nameof(navigator));
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.loading = loading ?? throw new ArgumentNullException(nameof(loading));
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.paths = paths ?? throw new ArgumentNullException(nameof(paths));

            this.track.RunningChanged += Track_RunningChanged;
            this.map.StatusChanged += Map_StatusChanged;
        }

        /// <summary>
        /// 主菜单项（固定顺序，视图按下标转交回 <see cref="HandleMainMenuAsync"/>）。
        /// </summary>
        public IReadOnlyList<string> MainMenuItems { get; } = new[] { "测量长度", "测量面积", "设置", "退出" };

        /// <summary>
        /// 测量按钮的菜单项。
        /// </summary>
        public IReadOnlyList<string> MeterMenuItems { get; } = new[] { "测量长度", "测量面积" };

        /// <summary>
        /// 编辑浮条是否应当显示（选择/绘制状态）。
        /// </summary>
        public bool IsEditBarVisible => map.Status is MapViewStatus.Select or MapViewStatus.Draw;

        /// <summary>
        /// 轨迹浮条是否应当显示。
        /// </summary>
        public bool IsTrackBarVisible => track.IsRunning;

        /// <summary>
        /// 启动编排：申请权限、提示上次崩溃、初始化定位显示。
        /// </summary>
        public async Task InitializeAsync()
        {
            await shell.RequestLocationPermissionAsync();
            await shell.RequestNotificationPermissionAsync();
            await CheckCrashAsync();
            await map.InitializeLocationDisplayAsync();
        }

        /// <summary>
        /// 上次崩溃提示：同一文件只提示一次。
        /// </summary>
        public async Task CheckCrashAsync()
        {
            string file;
            try
            {
                if (!Directory.Exists(paths.LogsPath))
                {
                    return;
                }
                file = Directory.EnumerateFiles(paths.LogsPath, "Crash*.log")
                    .OrderByDescending(p => p)
                    .FirstOrDefault();
            }
            catch (Exception ex)
            {
                SetError($"读取崩溃日志失败：{ex.Message}");
                return;
            }

            if (file == null || file == settings.LastCrashFile)
            {
                return;
            }

            settings.LastCrashFile = file;
            settings.Save();
            string content;
            try
            {
                content = File.ReadAllText(file);
            }
            catch (Exception ex)
            {
                content = ex.Message;
            }
            await dialogs.ShowInfoAsync("上一次崩溃", content);
        }

        /// <summary>
        /// 处理主菜单选择。视图负责把“设置”这类纯界面动作截走，其余交给这里。
        /// </summary>
        public Task HandleMainMenuAsync(int index)
        {
            return index switch
            {
                0 => StartMeasureAsync(true),
                1 => StartMeasureAsync(false),
                3 => ConfirmAndExitAsync(),
                _ => Task.CompletedTask,
            };
        }

        /// <summary>
        /// 处理测量菜单选择。
        /// </summary>
        public Task HandleMeterMenuAsync(int index)
        {
            return index switch
            {
                0 => StartMeasureAsync(true),
                1 => StartMeasureAsync(false),
                _ => Task.CompletedTask,
            };
        }

        /// <summary>
        /// 开始测量。地图未就绪时给出提示而不是静默失败。
        /// </summary>
        public async Task StartMeasureAsync(bool length)
        {
            if (!map.IsLoaded)
            {
                await shell.ShowToastAsync("地图尚未加载完成");
                return;
            }
            if (length)
            {
                map.StartMeasureLength();
            }
            else
            {
                map.StartMeasureArea();
            }
        }

        /// <summary>
        /// 取“缩放到图层”的候选项：第一项是“全部”，其后是可见图层名。
        /// </summary>
        public IReadOnlyList<string> GetZoomTargets()
        {
            List<string> items = new() { "全部" };
            items.AddRange(map.VisibleLayers.Select(p => p.Name));
            return items;
        }

        /// <summary>
        /// 缩放到指定候选项。<paramref name="index"/> 为 0 表示全部图层。
        /// </summary>
        public async Task ZoomToTargetAsync(int index)
        {
            IReadOnlyList<IMapLayerInfo> layers = map.VisibleLayers;
            if (layers.Count == 0)
            {
                await shell.ShowToastAsync("没有可见图层");
                return;
            }

            using (loading.Begin("正在查找范围"))
            {
                try
                {
                    Envelope extent;
                    if (index <= 0)
                    {
                        EnvelopeBuilder builder = new EnvelopeBuilder(SpatialReferences.Wgs84);
                        foreach (IMapLayerInfo layer in layers)
                        {
                            Envelope layerExtent = await layer.QueryExtentAsync(new QueryParameters());
                            if (layerExtent != null)
                            {
                                builder.UnionOf(layerExtent);
                            }
                        }
                        extent = builder.ToGeometry();
                    }
                    else
                    {
                        IMapLayerInfo layer = layers[index - 1];
                        extent = await layer.QueryExtentAsync(new QueryParameters());
                    }

                    if (extent == null || extent.IsEmpty)
                    {
                        await shell.ShowToastAsync("没有查询到范围");
                        return;
                    }
                    await map.ZoomToGeometryAsync(extent);
                }
                catch (Exception ex)
                {
                    await dialogs.ShowErrorAsync(ex, "缩放到图层失败");
                }
            }
        }

        /// <summary>
        /// 退出流程：正在记录轨迹时先询问是否停止；确认后走平台退出。
        /// </summary>
        public async Task ConfirmAndExitAsync()
        {
            if (track.IsRunning)
            {
                bool stop = await dialogs.ShowYesNoAsync("退出", "正在进行轨迹记录，是否停止？");
                if (!stop)
                {
                    return;
                }
                track.Stop();
            }
            await navigator.ExitAsync();
        }

        private void Track_RunningChanged(object sender, EventArgs e)
        {
            OnPropertyChanged(nameof(IsTrackBarVisible));
            if (track.IsRunning)
            {
                shell.OpenPanel(MobilePanel.TrackBar);
            }
            else
            {
                shell.ClosePanel(MobilePanel.TrackBar);
            }
        }

        private void Map_StatusChanged(object sender, EventArgs e)
        {
            OnPropertyChanged(nameof(IsEditBarVisible));
            if (IsEditBarVisible)
            {
                shell.OpenPanel(MobilePanel.EditBar);
            }
            else
            {
                shell.ClosePanel(MobilePanel.EditBar);
            }
        }
    }
}
