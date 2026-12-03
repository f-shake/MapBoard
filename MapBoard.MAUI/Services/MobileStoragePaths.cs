using MapBoard.IO;
using MapBoard.Presentation.Services;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="IMobileStoragePaths"/> 的安卓实现：转发到 Core 的 <see cref="FolderPaths"/>。
    /// </summary>
    /// <remarks>
    /// 把静态目录访问收在实现侧一处，ViewModel 只认接口，测试里可以指向临时目录。
    /// <see cref="FolderPaths"/> 本身仍是静态类，改成注入属于跨工程改造，登记在 B11.1。
    /// </remarks>
    public sealed class MobileStoragePaths : IMobileStoragePaths
    {
        /// <inheritdoc />
        public string PackagePath => FolderPaths.PackagePath;

        /// <inheritdoc />
        public string TrackPath => FolderPaths.TrackPath;

        /// <inheritdoc />
        public string LogsPath => FolderPaths.LogsPath;

        /// <inheritdoc />
        public string ConfigPath => FolderPaths.ConfigPath;
    }
}
