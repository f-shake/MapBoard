using MapBoard.IO;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using System;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 设置对话框的状态与业务动作。
    /// </summary>
    /// <remarks>
    /// 留在这之外的是「只能由窗口/控件做的事」：<c>ContentDialog</c> 的宿主与 owner、
    /// 文件选择框的 owner、文件关联的注册表读写、<c>IsRunningAsUwp</c> 判定、数据目录切换（<c>CONFIG_HERE</c>/<c>CONFIG_UP</c>）
    /// 以及「应用并重启」时的窗口替换（经 <see cref="INavigator"/> 完成）。
    /// </remarks>
    public class SettingDialogViewModel : ViewModelBase
    {
        private readonly IBaseLayerService baseLayerService;
        private readonly ITileCacheService tileCacheService;
        private readonly INavigator navigator;
        private readonly IDialogService dialogService;
        private readonly ILoggerAdapter logger;

        /// <summary>
        /// 统计备份数量用的目录。正常运行时来自注入的目录集合，单测里换成临时目录。
        /// </summary>
        private readonly string backupPath;

        private BaseLayersPanelViewModel baseLayers;

        private bool formatGpxAssociated;

        private bool formatMbmpkgAssociated;

        private double cacheImportProgress;

        private bool isEnabled = true;

        private bool canClose = true;

        private bool isCacheOperationRunning;

        public SettingDialogViewModel(
            IBaseLayerService baseLayerService,
            ITileCacheService tileCacheService,
            INavigator navigator,
            IDialogService dialogService,
            ILoggerAdapter logger = null,
            string backupPath = null,
            IFolderPaths folderPaths = null,
            bool formatGpxAssociated = false,
            bool formatMbmpkgAssociated = false)
        {
            this.baseLayerService = baseLayerService ?? throw new ArgumentNullException(nameof(baseLayerService));
            this.tileCacheService = tileCacheService ?? throw new ArgumentNullException(nameof(tileCacheService));
            this.navigator = navigator ?? throw new ArgumentNullException(nameof(navigator));
            this.dialogService = dialogService ?? throw new ArgumentNullException(nameof(dialogService));
            this.logger = logger;
            // 正常运行时由组合根注入目录集合；单测显式传 backupPath 指到临时目录
            this.backupPath = backupPath ?? folderPaths?.BackupPath
                ?? throw new ArgumentException("备份目录未提供：请传 backupPath 或注入目录集合");
            // 初值直接写字段：构造期不应触发「用户改了关联」的通知
            this.formatGpxAssociated = formatGpxAssociated;
            this.formatMbmpkgAssociated = formatMbmpkgAssociated;
        }

        /// <summary>
        /// 用户勾选/取消 GPX 格式关联。注册表读写由视图完成，这里只发通知。
        /// </summary>
        public event EventHandler<bool> GpxAssociationChanged;

        /// <summary>
        /// 用户勾选/取消地图包格式关联。注册表读写由视图完成，这里只发通知。
        /// </summary>
        public event EventHandler<bool> MbmpkgAssociationChanged;

        /// <summary>
        /// 底图列表。设置页在窗口初始化后把 <c>BaseLayersPanel.ViewModel</c> 接管进来（两者必须是同一个集合）；
        /// 没接管时按需创建一个（单测与设计器场景）。
        /// </summary>
        public BaseLayersPanelViewModel BaseLayers
        {
            get
            {
                if (baseLayers == null)
                {
                    baseLayers = new BaseLayersPanelViewModel(baseLayerService) { Settings = Settings };
                }
                return baseLayers;
            }
        }

        /// <summary>
        /// 是否设置了 GPX 格式关联。
        /// </summary>
        public bool FormatGpxAssociated
        {
            get => formatGpxAssociated;
            set
            {
                if (SetProperty(ref formatGpxAssociated, value))
                {
                    GpxAssociationChanged?.Invoke(this, value);
                }
            }
        }

        /// <summary>
        /// 是否设置了地图画板地图包格式关联。
        /// </summary>
        public bool FormatMbmpkgAssociated
        {
            get => formatMbmpkgAssociated;
            set
            {
                if (SetProperty(ref formatMbmpkgAssociated, value))
                {
                    MbmpkgAssociationChanged?.Invoke(this, value);
                }
            }
        }

        /// <summary>
        /// 当前备份数量。
        /// </summary>
        public int CurrentBackupCount =>
            Directory.Exists(backupPath)
                ? Directory.EnumerateFiles(backupPath, "*.mbmpkg").Count()
                : 0;

        /// <summary>
        /// 主题。0 自动 / 1 亮色 / 2 暗色，直接对应配置里的 0 / 1 / 2。
        /// </summary>
        /// <remarks>
        /// 迁移前这里把暗色写成 <c>-1</c>，而真正消费它的主题应用逻辑只认 0/1/2，
        /// <c>-1</c> 会落到 <c>ElementTheme.Default</c> —— 于是「暗色」在亮色系统上根本不生效。
        /// B9 把 <c>Theme</c> 收进 <see cref="Services.ISettingsService"/> 时顺手掰正（D77）；
        /// 旧配置里的 <c>-1</c> 仍然按暗色读，免得打开设置页就抛。
        /// </remarks>
        public int Theme
        {
            get => Settings == null
                ? 0
                : Settings.Theme switch
                {
                    0 => 0,
                    1 => 1,
                    2 => 2,
                    -1 => 2,
                    _ => throw new ArgumentOutOfRangeException(nameof(Theme), Settings.Theme, "未知的主题设置"),
                };
            set => Settings.Theme = value switch
            {
                0 => 0,
                1 => 1,
                2 => 2,
                _ => throw new ArgumentOutOfRangeException(nameof(value), value, "未知的主题序号"),
            };
        }

        /// <summary>
        /// 缓存导入进度（0~1）。
        /// </summary>
        public double CacheImportProgress
        {
            get => cacheImportProgress;
            private set => SetProperty(ref cacheImportProgress, value);
        }

        /// <summary>
        /// 整个窗口是否可用。导入缓存期间为 false（对应迁移前的 <c>SettingDialog.IsEnabled = false</c>）。
        /// </summary>
        public bool IsEnabled
        {
            get => isEnabled;
            private set => SetProperty(ref isEnabled, value);
        }

        /// <summary>
        /// 当前是否允许关闭窗口。备份、导入缓存期间为 false（对应迁移前的 <c>canClose</c> 字段）。
        /// </summary>
        public bool CanClose
        {
            get => canClose;
            private set => SetProperty(ref canClose, value);
        }

        /// <summary>
        /// 是否有缓存操作正在进行。两个缓存按钮据此禁用。
        /// </summary>
        public bool IsCacheOperationRunning
        {
            get => isCacheOperationRunning;
            private set => SetProperty(ref isCacheOperationRunning, value);
        }

        /// <summary>
        /// 接管宿主面板的 ViewModel。面板显示的是它自己的集合，设置页的增删、选中与「应用并重启」必须操作同一份，
        /// 否则两边各有一份列表：界面上的改动不会写回设置。
        /// </summary>
        public void AttachBaseLayers(BaseLayersPanelViewModel panelViewModel)
        {
            baseLayers = panelViewModel ?? throw new ArgumentNullException(nameof(panelViewModel));
            OnPropertyChanged(nameof(BaseLayers));
        }

        /// <summary>
        /// 往列表里加一个底图（不负责选中与滚动）。
        /// </summary>
        public void AddBaseLayer(BaseLayerInfo layer)
        {
            if (layer == null)
            {
                throw new ArgumentNullException(nameof(layer));
            }
            BaseLayers.BaseLayers.Add(layer);
        }

        /// <summary>
        /// 删除当前选中的底图。
        /// </summary>
        public void RemoveSelectedBaseLayers()
        {
            foreach (BaseLayerInfo layer in BaseLayers.SelectedItems.ToList())
            {
                BaseLayers.BaseLayers.Remove(layer);
            }
            // 被删掉的可能正是当前选中项；显式清掉，避免「删除」按钮仍处于可用状态
            BaseLayers.SelectedItem = null;
        }

        /// <summary>
        /// 把列表里的底图写回设置（点「应用并重启」时调用）。
        /// </summary>
        public void ApplyBaseLayers()
        {
            if (Settings == null)
            {
                return;
            }
            Settings.BaseLayers = BaseLayers.BaseLayers.ToList();
        }

        /// <summary>
        /// 重建主窗口（「应用并重启」「重启应用」）。
        /// </summary>
        public Task RestartAsync() => navigator.RestartMainWindowAsync();

        /// <summary>
        /// 按当前设置重设所有地图视图的水印。
        /// </summary>
        public void RefreshWatermark() => baseLayerService.RefreshWatermark();

        /// <summary>
        /// 刷新「当前共 N 个」的备份数量。
        /// </summary>
        public void RefreshBackupCount()
        {
            OnPropertyChanged(nameof(CurrentBackupCount));
        }

        /// <summary>
        /// 备份开始：备份期间不允许关闭窗口。
        /// </summary>
        public void BeginBackup()
        {
            CanClose = false;
        }

        /// <summary>
        /// 备份结束：恢复关闭。
        /// </summary>
        public void EndBackup()
        {
            CanClose = true;
        }

        /// <summary>
        /// 关窗前调用。忙碌时返回 false；否则把设置落盘并返回 true。
        /// </summary>
        public bool OnWindowClosing()
        {
            if (!CanClose)
            {
                return false;
            }
            Settings?.Save();
            return true;
        }

        /// <summary>
        /// 清除瓦片缓存。
        /// </summary>
        public async Task ClearCachesAsync()
        {
            if (IsCacheOperationRunning)
            {
                return;
            }
            IsCacheOperationRunning = true;
            CanClose = false;
            try
            {
                await tileCacheService.ClearAsync();
                await dialogService.ShowInfoAsync("清除缓存", "已清除缓存");
            }
            catch (Exception ex)
            {
                logger?.Error("清除缓存", ex);
                await dialogService.ShowErrorAsync(ex, "清除缓存失败");
            }
            finally
            {
                IsCacheOperationRunning = false;
                CanClose = true;
            }
        }

        /// <summary>
        /// 从另一个缓存数据库导入并合并瓦片。
        /// </summary>
        /// <param name="path">要导入的数据库路径。为空时直接返回。</param>
        public async Task ImportCachesAsync(string path)
        {
            if (string.IsNullOrEmpty(path) || IsCacheOperationRunning)
            {
                return;
            }
            CacheImportProgress = 0;
            IsCacheOperationRunning = true;
            CanClose = false;
            IsEnabled = false;
            try
            {
                await tileCacheService.MergeImportAsync(path, new DelegateProgress(p => CacheImportProgress = p));
                CacheImportProgress = 1;
            }
            catch (Exception ex)
            {
                // 与迁移前一致：先把窗口恢复可用再弹错误框，否则 ContentDialog 会跟着被禁用
                IsEnabled = true;
                await dialogService.ShowErrorAsync(ex, "合并失败");
            }
            finally
            {
                IsEnabled = true;
                IsCacheOperationRunning = false;
                CanClose = true;
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        /// <summary>
        /// 同步转发的进度实现。
        /// </summary>
        /// <remarks>
        /// 不用 <see cref="Progress{T}"/>：它会把回调投递到同步上下文/线程池，单测里返回时进度可能还没跑完，
        /// 而且原实现就是在后台线程直接写属性（标量属性的绑定更新由 WPF 负责跨线程）。
        /// </remarks>
        private sealed class DelegateProgress : IProgress<double>
        {
            private readonly Action<double> action;

            public DelegateProgress(Action<double> action)
            {
                this.action = action;
            }

            public void Report(double value) => action(value);
        }
    }
}
