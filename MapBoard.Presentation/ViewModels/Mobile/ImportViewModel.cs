using MapBoard.IO;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 地图包面板：列出地图包目录里的 <c>.mbmpkg</c>，并处理导入。
    /// </summary>
    /// <remarks>
    /// 文件选择器与“导入后关面板”以外的平台动作都在这里：目录来自注入的
    /// <see cref="IMobileStoragePaths"/>（测试可指向临时目录），关闭面板走 <see cref="IMobileShell"/>，
    /// 进度框与错误提示走共享服务。导入本身是 Core 的 <see cref="Package.ImportMapAsync"/>，不依赖界面类型。
    /// </remarks>
    public sealed class ImportViewModel : MobileViewModelBase
    {
        private readonly IMobileStoragePaths paths;

        private readonly IDialogService dialogs;

        private readonly ILoadingService loading;

        private readonly IMobileShell shell;

        private ObservableCollection<PackageFileInfo> files = new();

        public ImportViewModel(
            IMobileStoragePaths paths,
            IDialogService dialogs,
            ILoadingService loading,
            IMobileShell shell)
        {
            this.paths = paths ?? throw new ArgumentNullException(nameof(paths));
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.loading = loading ?? throw new ArgumentNullException(nameof(loading));
            this.shell = shell ?? throw new ArgumentNullException(nameof(shell));
        }

        /// <summary>
        /// 可导入的地图包，最新的在前，最多 50 条。
        /// </summary>
        public ObservableCollection<PackageFileInfo> Files
        {
            get => files;
            private set => SetProperty(ref files, value);
        }

        /// <summary>
        /// 重新枚举地图包目录。目录不存在时显示空列表（首次启动的常态，不算错误）。
        /// </summary>
        public async Task LoadFilesAsync()
        {
            string directory = paths.PackagePath;
            if (string.IsNullOrEmpty(directory) || !Directory.Exists(directory))
            {
                Files = new ObservableCollection<PackageFileInfo>();
                return;
            }

            List<PackageFileInfo> result = new();
            try
            {
                await Task.Run(() =>
                {
                    foreach (string file in Directory
                        .EnumerateFiles(directory, "*.mbmpkg")
                        .OrderDescending()
                        .Take(50))
                    {
                        result.Add(new PackageFileInfo(file));
                    }
                });
            }
            catch (Exception ex)
            {
                // 面板没有状态栏可以放原因，至少留一条调试日志，避免“打开是空的却不知道为什么”
                Debug.WriteLine($"枚举地图包目录失败：{directory}；{ex}");
            }

            // 一次性替换，避免边清空边添加时与列表布局撞车
            Files = new ObservableCollection<PackageFileInfo>(result);
        }

        /// <summary>
        /// 导入一个地图包，成功后关闭本面板。
        /// </summary>
        /// <param name="file">地图包完整路径。</param>
        /// <param name="layers">当前地图的图层集合（由视图从地图控件取出）。</param>
        public async Task ImportAsync(string file, MapLayerCollection layers)
        {
            if (string.IsNullOrEmpty(file) || layers == null)
            {
                return;
            }

            using (loading.Begin("正在导入地图"))
            {
                try
                {
                    await Package.ImportMapAsync(file, layers);
                    shell.ClosePanel(MobilePanel.Import);
                }
                catch (Exception ex)
                {
                    await dialogs.ShowErrorAsync(ex, "加载失败");
                }
            }
        }
    }
}
