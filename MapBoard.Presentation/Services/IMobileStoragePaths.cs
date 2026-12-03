namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 安卓端用到的目录路径。
    /// </summary>
    /// <remarks>
    /// 存在的理由是可测性：<c>FolderPaths</c> 是 Core 里的静态类，ViewModel 直接读它就没法在测试里指向临时目录。
    /// 平台实现先转发到 <c>FolderPaths</c>，把静态访问收在实现侧一处；把 <c>FolderPaths</c> 本身改成注入
    /// 属于跨工程改造，登记在 B11.1，不在本批。
    /// </remarks>
    public interface IMobileStoragePaths
    {
        /// <summary>
        /// 地图包（.mbmpkg）所在目录。
        /// </summary>
        string PackagePath { get; }

        /// <summary>
        /// 轨迹（.gpx）所在目录。
        /// </summary>
        string TrackPath { get; }

        /// <summary>
        /// 崩溃日志所在目录。
        /// </summary>
        string LogsPath { get; }

        /// <summary>
        /// 配置文件所在路径。
        /// </summary>
        string ConfigPath { get; }
    }
}
