namespace MapBoard.IO
{
    /// <summary>
    /// 进程内的应用目录集合。
    /// </summary>
    /// <remarks>
    /// B11.1 之前这里是静态类 <c>FolderPaths</c>：静态构造按 <c>Parameters.AppType</c> 分平台算路径、
    /// 并顺手建目录。它的副作用在“碰到类型”时就发生（D76 的同类问题），测试也没法把路径指向临时目录。
    /// 现在改成实例：由各平台组合根创建一次、建好目录后注入；Core 不再自己决定目录。
    /// 实现必须保持原有路径算式与目录名不变——路径一变，旧配置/轨迹/瓦片缓存就等于“丢失”。
    /// </remarks>
    public interface IFolderPaths
    {
        /// <summary>
        /// 配置文件路径。
        /// </summary>
        string ConfigPath { get; }

        /// <summary>
        /// 数据目录（工程数据库、图层的所在目录）。
        /// </summary>
        string DataPath { get; }

        /// <summary>
        /// 备份目录。
        /// </summary>
        string BackupPath { get; }

        /// <summary>
        /// 日志目录。
        /// </summary>
        string LogsPath { get; }

        /// <summary>
        /// GPX 录制目录。安卓端没有该目录，为 null。
        /// </summary>
        string RecordsPath { get; }

        /// <summary>
        /// 轨迹历史文件路径。安卓端没有该文件，为 null。
        /// </summary>
        string TrackHistoryPath { get; }

        /// <summary>
        /// 轨迹目录。桌面端没有该目录，为 null。
        /// </summary>
        string TrackPath { get; }

        /// <summary>
        /// 地图包目录。桌面端没有该目录，为 null。
        /// </summary>
        string PackagePath { get; }

        /// <summary>
        /// 瓦片缓存目录。
        /// </summary>
        string CachePath { get; }

        /// <summary>
        /// 按原 <c>FolderPaths</c> 静态构造的清单创建目录（幂等）。
        /// </summary>
        /// <remarks>
        /// 组合根必须在启动早期调用一次，且要早于 log4net 追加器、瓦片缓存初始化等使用方；
        /// 原来“第一次触碰静态类就建目录”的时机由这次显式调用替代。
        /// </remarks>
        void EnsureDirectories();
    }
}
