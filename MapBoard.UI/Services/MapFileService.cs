using MapBoard.IO;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.Threading.Tasks;
using System.Windows;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IMapFileService"/> 的桌面实现。
    /// </summary>
    /// <remarks>
    /// <para>
    /// 真正的读写仍然调用 <see cref="IOUtility"/>（本批不改它的方法签名），这里只解决两件事：
    /// 一是把 <c>Window</c>/地图视图从“调用方传”变成“自己从当前主窗口取”，
    /// 二是把动作包进窗口的加载遮罩，保持原来 <c>DoAsync</c> 的观感与文案（导入/导出各一条）。
    /// </para>
    /// <para>
    /// 遮罩放在实现侧而不是 ViewModel 侧：导入时要按阶段改文案（“正在备份当前地图”→“正在导入新的地图”），
    /// 那份进度参数只有窗口的遮罩发得出来。
    /// </para>
    /// </remarks>
    public class MapFileService : IMapFileService
    {
        private readonly ISettingsService settings;
        private readonly IFolderPaths folderPaths;
        private readonly WindowFactory windows;

        public MapFileService(ISettingsService settings, IFolderPaths folderPaths, WindowFactory windows)
        {
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.folderPaths = folderPaths ?? throw new ArgumentNullException(nameof(folderPaths));
            this.windows = windows ?? throw new ArgumentNullException(nameof(windows));
        }

        /// <inheritdoc />
        public bool SupportsFileGeodatabase
        {
            get
            {
#if RELEASEWITHOUTGDAL
                return false;
#else
                return true;
#endif
            }
        }

        /// <inheritdoc />
        public string ProgramDirectoryPath => FzLib.Application.ApplicationInfo.ProgramDirectoryPath;

        /// <inheritdoc />
        public Task<string> ChooseExportPathAsync(ExportMapType type)
        {
            return Task.FromResult(IOUtility.GetExportMapPath(type, GetHostWindow()));
        }

        /// <inheritdoc />
        public Task<string> ChooseImportPathAsync(ImportMapType type)
        {
            return Task.FromResult(IOUtility.GetImportMapPath(type, GetHostWindow()));
        }

        /// <inheritdoc />
        public Task ExportAsync(string path, ExportMapType type)
        {
            MainWindow host = GetHostWindow();
            return host.DoAsync(
                _ => IOUtility.ExportMapAsync(host, path, host.MapView, host.Layers, type, settings),
                "正在导出");
        }

        /// <inheritdoc />
        public Task ImportAsync(string path, ImportMapType type)
        {
            MainWindow host = GetHostWindow();
            return host.DoAsync(
                p => IOUtility.ImportMapAsync(host, path, host.Layers, type, p, settings, folderPaths, windows),
                "正在导入");
        }

        /// <inheritdoc />
        public Task OpenFolderAsync(string path)
        {
            return IOUtility.TryOpenInShellAsync(path);
        }

        /// <summary>
        /// 取当前主窗口。导入导出菜单只在主窗口上，窗口本身就是所有对话框的 owner 与遮罩宿主。
        /// </summary>
        private static MainWindow GetHostWindow()
        {
            if (Application.Current?.MainWindow is MainWindow host)
            {
                return host;
            }
            // 只有“命令行直接打开 GPX 工具箱”这一种启动方式下当前目录里没有主窗口，
            // 而那种启动方式根本没有导入导出入口，所以走到这里就是调用点错了，直接暴露而不是静默失败
            throw new InvalidOperationException("导入导出需要主窗口");
        }
    }
}
