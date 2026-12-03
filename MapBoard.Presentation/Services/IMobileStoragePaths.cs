using MapBoard.IO;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 安卓端用到的目录路径（B11 的旧接口，保留给只关心这四项的 ViewModel）。
    /// </summary>
    /// <remarks>
    /// B11.1 起继承 <see cref="IFolderPaths"/>：实现类（MAUI 的 <c>MobileStoragePaths</c>）现在同时是
    /// 安卓端的唯一路径源，不再转发 Core 的静态 <c>FolderPaths</c>。
    /// </remarks>
    public interface IMobileStoragePaths : IFolderPaths
    {
    }
}
