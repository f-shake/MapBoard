using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Caption
{
    /// <summary>
    /// 主窗口的状态与编排：就绪状态、绘制按钮的形态、全选、清除要素历史、
    /// 导入/导出/打开目录、加载地图包，以及关窗前的保存与备份。
    /// </summary>
    /// <remarks>
    /// <para>
    /// 与视图的分界：这里不碰任何控件。绘制菜单用到的 ArcGIS 工具对象与按钮字典、
    /// 窗口的显示/隐藏与拆解、拖放事件解析、左侧栏动画都留在视图。
    /// </para>
    /// <para>
    /// 就绪状态与绘制按钮形态由交互门面的状态事件、图层集合的变更通知驱动，
    /// 视图不再需要“某个事件发生了就去刷新按钮”这类代码。
    /// </para>
    /// <para>
    /// 两处 <c>protected virtual</c> 是写作“退出时保存图层配置”和“退出时备份”的接缝：
    /// 它们直接写盘/打包，用例无法用假实现替换，所以由用例派生一个子类计次。
    /// </para>
    /// </remarks>
    public class MainWindowViewModel : ViewModelBase, IDisposable
    {
        private readonly MapLayerCollection layers;
        private readonly IMapInteractionService interaction;
        private readonly IMapFileService mapFileService;
        private readonly IDialogService dialog;
        private readonly INotificationService notification;
        private readonly ILoadingService loading;
        private readonly IFolderPaths folderPaths;
        private readonly ILoggerAdapter logger;

        private GeometryType? visibleDrawKind;
        private bool showGenericDrawButton;
        private bool isReady;
        private bool canBeClosed = true;

        /// <summary>
        /// 是否已经在关窗流程里。第二次点关闭直接返回 false，不重复保存与备份。
        /// </summary>
        private bool isClosing;
        private bool isProgramInitialized;
        private bool disposed;

        /// <summary>
        /// 构造 ViewModel。
        /// </summary>
        /// <param name="layers">当前工程的图层集合（选择、全选、历史、保存都从它出发）。</param>
        /// <param name="interaction">地图交互门面；必须在地图加载完成之后才拿得到，所以本类也要等加载完成再建。</param>
        /// <param name="mapFileService">导入导出的编排入口。</param>
        /// <param name="dialog">询问与错误提示。</param>
        /// <param name="notification">轻量提示（蛇条）。</param>
        /// <param name="loading">长耗时操作的遮罩。</param>
        /// <param name="logger">日志；允许为 null（日志设施未就绪时不至于崩）。</param>
        public MainWindowViewModel(
            MapLayerCollection layers,
            IMapInteractionService interaction,
            IMapFileService mapFileService,
            IDialogService dialog,
            INotificationService notification,
            ILoadingService loading,
            IFolderPaths folderPaths,
            ILoggerAdapter logger)
        {
            this.layers = layers ?? throw new ArgumentNullException(nameof(layers));
            this.interaction = interaction ?? throw new ArgumentNullException(nameof(interaction));
            this.mapFileService = mapFileService ?? throw new ArgumentNullException(nameof(mapFileService));
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.notification = notification ?? throw new ArgumentNullException(nameof(notification));
            this.loading = loading ?? throw new ArgumentNullException(nameof(loading));
            this.folderPaths = folderPaths ?? throw new ArgumentNullException(nameof(folderPaths));
            this.logger = logger;

            // 地图任务（就绪/绘制/选择）与选择集合的变化都从门面这一个事件来，
            // 每个都转成一次完整刷新：属性值没变时 SetProperty 不会重复发通知
            interaction.StateChanged += Interaction_StateChanged;
            layers.PropertyChanged += Layers_PropertyChanged;
            layers.LayerPropertyChanged += Layers_LayerPropertyChanged;
            Refresh();
        }

        /// <summary>
        /// 地图是否已经就绪（可以开始操作）。
        /// </summary>
        public bool IsReady
        {
            get => isReady;
            private set => SetProperty(ref isReady, value);
        }

        /// <summary>
        /// 当前应该显示哪一种几何类型的绘制按钮；null 表示不显示任何专用绘制按钮。
        /// </summary>
        /// <remarks>
        /// 只回答“该画什么”，不回答“用哪个按钮、用哪个工具对象”：
        /// 按钮与 FreehandTool/ShapeTool 的映射留在视图，本类不引用任何控件类型。
        /// </remarks>
        public GeometryType? VisibleDrawKind
        {
            get => visibleDrawKind;
            private set
            {
                if (SetProperty(ref visibleDrawKind, value))
                {
                    OnPropertyChanged(nameof(ShowPointDrawButton));
                    OnPropertyChanged(nameof(ShowMultiPointDrawButton));
                    OnPropertyChanged(nameof(ShowPolylineDrawButton));
                    OnPropertyChanged(nameof(ShowPolygonDrawButton));
                }
            }
        }

        /// <summary>
        /// 是否显示通用「绘制」按钮（没有选中可编辑图层时）。
        /// </summary>
        public bool ShowGenericDrawButton
        {
            get => showGenericDrawButton;
            private set => SetProperty(ref showGenericDrawButton, value);
        }

        /// <summary>
        /// 是否显示「点」绘制按钮。
        /// </summary>
        public bool ShowPointDrawButton => VisibleDrawKind == GeometryType.Point;

        /// <summary>
        /// 是否显示「多点」绘制按钮。
        /// </summary>
        public bool ShowMultiPointDrawButton => VisibleDrawKind == GeometryType.Multipoint;

        /// <summary>
        /// 是否显示「折线」绘制按钮。
        /// </summary>
        public bool ShowPolylineDrawButton => VisibleDrawKind == GeometryType.Polyline;

        /// <summary>
        /// 是否显示「多边形」绘制按钮。
        /// </summary>
        public bool ShowPolygonDrawButton => VisibleDrawKind == GeometryType.Polygon;

        /// <summary>
        /// 当前是否允许关窗。导出期间为 false——与原来“导出时窗口不许关”的语义一致。
        /// </summary>
        public bool CanBeClosed
        {
            get => canBeClosed;
            private set => SetProperty(ref canBeClosed, value);
        }

        /// <summary>
        /// 程序是否已经初始化完成。由视图在关窗前告知——它记的是窗口基类初始化链的结果，
        /// 视图侧的字段，共享层拿不到。
        /// </summary>
        public bool IsProgramInitialized
        {
            get => isProgramInitialized;
            set => SetProperty(ref isProgramInitialized, value);
        }

        /// <inheritdoc />
        public override bool Validate()
        {
            return true;
        }

        /// <summary>
        /// 按当前地图与选中的图层刷新就绪状态和绘制按钮形态。
        /// </summary>
        public void Refresh()
        {
            IsReady = interaction.CurrentTask == BoardTask.Ready;
            RefreshDrawButtons();
        }

        /// <summary>
        /// 全选当前图层。图层为空时给一条提示。
        /// </summary>
        public async Task SelectAllAsync()
        {
            IMapLayerInfo layer = layers.Selected;
            if (layer == null)
            {
                return;
            }

            using (loading.Begin("正在全选"))
            {
                Feature[] features = (await layer.QueryFeaturesAsync(new QueryParameters())).ToArray();
                if (features.Length == 0)
                {
                    await notification.ShowErrorAsync("该图层为空");
                    return;
                }
                // 门面没有“查全部要素”的成员，但查询本身是图层集合的能力，选择交给门面已有的方法。
                // 不为了这一处扩门面签名。
                await interaction.SelectFeaturesAsync(features, true);
            }
        }

        /// <summary>
        /// 清除所有图层的要素历史。
        /// </summary>
        public void ClearHistories()
        {
            foreach (IMapLayerInfo layer in layers.OfType<IMapLayerInfo>())
            {
                layer.Histories.Clear();
            }
        }

        /// <summary>
        /// 导出当前地图。用户取消选择路径时静默返回。
        /// </summary>
        public async Task ExportAsync(ExportMapType type)
        {
            if (!layers.Any())
            {
                await notification.ShowErrorAsync("没有任何数据");
                return;
            }

            // 导出期间不允许关窗（原实现的 canClosing）
            CanBeClosed = false;
            try
            {
                string path = type == ExportMapType.MapPackageFtp
                    ? await dialog.ShowInputAsync("FTP地址", Settings?.LastFTP)
                    : await mapFileService.ChooseExportPathAsync(type);
                if (!string.IsNullOrWhiteSpace(path))
                {
                    await mapFileService.ExportAsync(path, type);
                }
            }
            catch (Exception ex)
            {
                // 导出实现自己会弹一次“导出失败”；能走到这里的是更外层的意外（取不到主窗口等），
                // 不能让它冒到全局（Debug 构建没有全局异常处理）
                logger?.Error("导出失败", ex);
                await dialog.ShowErrorAsync(ex, "导出失败");
            }
            finally
            {
                // 原实现把复位写在方法末尾，中途抛异常会让窗口永远关不掉；这里放 finally
                CanBeClosed = true;
            }
        }

        /// <summary>
        /// 导入地图/图层。
        /// </summary>
        /// <param name="type">导入类型。</param>
        /// <param name="path">已经确定的源路径；为 null 时弹文件选择框让用户挑。</param>
        /// <remarks>
        /// <paramref name="path"/> 这个重载是给“双击/命令行带着路径进来”用的：那种场景下用户已经选过文件了，
        /// 再弹一次选择框等于把传进来的路径丢掉（B9 复核发现的回归，见 <see cref="LoadMbmpkgAsync"/>）。
        /// 这条路径也不做 GDAL 守卫——原实现的 LoadMbmpkg 就没有这道拦截。
        /// </remarks>
        public async Task ImportAsync(ImportMapType type, string path = null)
        {
            // 无 GDAL 的构建里，原实现是任何导入都直接提示（不只是 FileGDB 那一项），这里保持等价。
            // 但“带着路径进来”的那条不走这个判断：地图包/图层包不需要 GDAL，拦下来等于功能没了。
            bool pathProvidedAndNeedsNoGdal = path != null
                && type is ImportMapType.MapPackageOverwrite or ImportMapType.LayerPackge;
            if (!pathProvidedAndNeedsNoGdal && !mapFileService.SupportsFileGeodatabase)
            {
                await dialog.ShowErrorAsync($"当前版本的{nameof(MapBoard)}不包含GDAL，无法使用FileGDB相关功能");
                return;
            }

            try
            {
                if (path == null)
                {
                    path = await mapFileService.ChooseImportPathAsync(type);
                }
                if (path != null)
                {
                    await mapFileService.ImportAsync(path, type);
                }
            }
            catch (Exception ex)
            {
                logger?.Error("导入失败", ex);
                await dialog.ShowErrorAsync(ex, "导入失败");
            }
        }

        /// <summary>
        /// 打开一个程序目录。标识与「目录」菜单项的 Tag 一一对应。
        /// </summary>
        /// <param name="which">1 数据目录 / 2 程序目录 / 3 配置目录 / 4 备份目录。</param>
        public async Task OpenFolderAsync(string which)
        {
            string path = which switch
            {
                "1" => folderPaths.DataPath,
                "2" => mapFileService.ProgramDirectoryPath,
                "3" => Path.GetDirectoryName(folderPaths.ConfigPath),
                "4" => folderPaths.BackupPath,
                _ => throw new ArgumentOutOfRangeException(nameof(which), which, "未知的目录标识")
            };
            await mapFileService.OpenFolderAsync(path);
        }

        /// <summary>
        /// 加载地图包（会先问一句，因为会覆盖当前所有图层）。
        /// </summary>
        public async Task LoadMbmpkgAsync(string path)
        {
            if (!File.Exists(path))
            {
                await dialog.ShowErrorAsync("找不到文件" + path);
                return;
            }
            if (await dialog.ShowYesNoAsync("加载地图包", "是否加载地图包？这将会覆盖当前的所有图层"))
            {
                // 路径是“双击 .mbmpkg / 命令行参数”带进来的，直接用它导入；
                // 交给 ImportAsync 弹选择框等于把用户刚点过的那个文件丢掉（B9 复核阻断项）
                await ImportAsync(ImportMapType.MapPackageOverwrite, path);
            }
        }

        /// <summary>
        /// 关窗前的编排：保存配置、按需保存图层配置、拦截绘制中、按需备份。
        /// </summary>
        /// <returns>true 表示可以关窗；false 表示保持窗口打开（原因已经提示或本来就不允许关）。</returns>
        /// <remarks>
        /// 真正的 Hide/Teardown/Close/e.Cancel 在视图。与原实现相比有一处顺序差异：
        /// 原实现是“先隐藏窗口再备份”，现在备份必须在视图隐藏之前完成（视图要等本方法返回 true 才隐藏），
        /// 所以备份期间窗口仍可见。
        /// </remarks>
        public async Task<bool> CanCloseAsync()
        {
            if (!CanBeClosed)
            {
                return false;
            }

            // 重入保护：视图现在是“await 本方法 → Hide()”，备份要跑几秒、期间窗口还能点关闭。
            // 没有这道闸，第二次点击会再存一次配置、再存一次图层、再备份一次——同一秒里的两个备份文件
            // 会互相写坏；第二路的续体还会对已经关掉的窗口再 Hide()/Close()。
            if (isClosing)
            {
                return false;
            }
            isClosing = true;
            try
            {
                Settings?.Save();
                if (IsProgramInitialized)
                {
                    SaveLayerConfiguration();
                }

                if (interaction.CurrentTask == BoardTask.Draw)
                {
                    // 这次不算“正在关”，把闸放开：用户结束绘制后还要能再关一次
                    isClosing = false;
                    await dialog.ShowErrorAsync("请先结束绘制");
                    return false;
                }

                if (Settings?.BackupWhenExit == true)
                {
                    try
                    {
                        await BackupOnExitAsync(Settings?.MaxBackupCount ?? 0);
                    }
                    catch (Exception ex)
                    {
                        // 备份失败只写日志，不弹框（与原实现一致）
                        logger?.Error("退出时备份失败", ex);
                    }
                }

                return true;
            }
            catch
            {
                // 保存或备份抛异常时要把闸放开：否则异常被全局处理器接住之后，窗口就再也关不掉了
                isClosing = false;
                throw;
            }
        }

        /// <summary>
        /// 退出时写图层配置。写成 virtual 只为给用例留计次的接缝。
        /// </summary>
        protected virtual void SaveLayerConfiguration()
        {
            layers.Save();
        }

        /// <summary>
        /// 退出时备份。写成 virtual 只为给用例留计次的接缝。
        /// </summary>
        protected virtual Task BackupOnExitAsync(int maxBackupCount)
        {
            return Package.BackupAsync(layers, maxBackupCount, folderPaths);
        }

        /// <summary>
        /// 退订所有事件。主窗口关闭时调用：图层集合活得比窗口久，不退订会让本 ViewModel 被钉住。
        /// </summary>
        public void Dispose()
        {
            if (disposed)
            {
                return;
            }
            disposed = true;
            interaction.StateChanged -= Interaction_StateChanged;
            layers.PropertyChanged -= Layers_PropertyChanged;
            layers.LayerPropertyChanged -= Layers_LayerPropertyChanged;
        }

        private void RefreshDrawButtons()
        {
            IMapLayerInfo selected = layers.Selected;
            if (selected != null && selected.Interaction.CanEdit)
            {
                VisibleDrawKind = selected.GeometryType switch
                {
                    GeometryType.Multipoint => GeometryType.Multipoint,
                    GeometryType.Point => GeometryType.Point,
                    GeometryType.Polyline => GeometryType.Polyline,
                    GeometryType.Polygon => GeometryType.Polygon,
                    // 可编辑但几何类型不受支持：一个都不显示（与原实现的 switch 默认分支等价）
                    _ => (GeometryType?)null
                };
                ShowGenericDrawButton = false;
            }
            else
            {
                VisibleDrawKind = null;
                ShowGenericDrawButton = true;
            }
        }

        private void Interaction_StateChanged(object sender, InteractionStateChangedEventArgs e)
        {
            Refresh();
        }

        private void Layers_PropertyChanged(object sender, System.ComponentModel.PropertyChangedEventArgs e)
        {
            // 当前选中的图层换了、或增减了图层，绘制按钮形态都要重算
            Refresh();
        }

        private void Layers_LayerPropertyChanged(object sender, LayerCollection.LayerPropertyChangedEventArgs e)
        {
            // 与原实现一致：只有“选中图层的可见性/几何类型变了”才影响绘制按钮
            if (e.Layer != null
                && ReferenceEquals(e.Layer, layers.Selected)
                && (e.PropertyName == nameof(LayerInfo.LayerVisible) || e.PropertyName == nameof(MapLayerInfo.GeometryType)))
            {
                Refresh();
            }
        }
    }
}
