using MapBoard.Util;
using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 地图文件的导入/导出服务：路径选择与真正的读写都在桌面端实现。
    /// </summary>
    /// <remarks>
    /// 单独抽一层的原因：导入导出既要用文件对话框（只能由平台侧弹），又要拿到当前地图与图层集合，
    /// 共享层的 ViewModel 两样都不该碰。ViewModel 只负责“什么时候导、导哪种、导完提示什么”。
    /// 遮罩与出错提示沿用原有实现（由桌面端实现内部完成），所以这里的动作方法只返回一个 Task。
    /// </remarks>
    public interface IMapFileService
    {
        /// <summary>
        /// 当前构建是否包含 GDAL（不支持 FileGDB 的构建返回 false）。
        /// </summary>
        /// <remarks>
        /// 用运行时属性而不是编译期符号来表达：共享层不该为某一份构建打条件编译，
        /// 而“这个构建能不能读文件地理数据库”本来就是实现侧的事实。
        /// </remarks>
        bool SupportsFileGeodatabase { get; }

        /// <summary>
        /// 程序所在目录（「目录」菜单的一项，路径由平台侧提供）。
        /// </summary>
        string ProgramDirectoryPath { get; }

        /// <summary>
        /// 让用户选择导出路径。用户取消时返回 null。
        /// </summary>
        Task<string> ChooseExportPathAsync(ExportMapType type);

        /// <summary>
        /// 让用户选择导入路径。用户取消时返回 null。
        /// </summary>
        Task<string> ChooseImportPathAsync(ImportMapType type);

        /// <summary>
        /// 把当前地图导出到指定路径。<paramref name="type"/> 决定导出成什么。
        /// </summary>
        Task ExportAsync(string path, ExportMapType type);

        /// <summary>
        /// 把指定路径的地图/图层数据导入当前工程。
        /// </summary>
        Task ImportAsync(string path, ImportMapType type);

        /// <summary>
        /// 在系统文件管理器里打开一个目录。
        /// </summary>
        Task OpenFolderAsync(string path);
    }
}
