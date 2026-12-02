namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 文件与目录选择对话框。
    /// </summary>
    /// <remarks>
    /// 返回 null（或空数组）表示用户取消，调用方不需要再区分“取消”和“选了个空值”。
    /// </remarks>
    public interface IFileDialogService
    {
        /// <summary>
        /// 选择一个已有文件。
        /// </summary>
        /// <param name="filter">Win32 过滤器字符串，例如“地图包|*.mbmpkg”。</param>
        string OpenFile(string filter);

        /// <summary>
        /// 选择多个已有文件。
        /// </summary>
        string[] OpenFiles(string filter);

        /// <summary>
        /// 选择保存路径。
        /// </summary>
        string SaveFile(string filter, string defaultFileName = null);

        /// <summary>
        /// 选择一个已有目录。
        /// </summary>
        string OpenFolder();
    }
}
