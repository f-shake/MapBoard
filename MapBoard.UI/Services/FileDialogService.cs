using MapBoard.Presentation.Services;
using Microsoft.Win32;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IFileDialogService"/> 的桌面实现：包装 <see cref="OpenFileDialog"/> / <see cref="SaveFileDialog"/> / <see cref="OpenFolderDialog"/>。
    /// </summary>
    public sealed class FileDialogService : IFileDialogService
    {
        public string OpenFile(string filter)
        {
            OpenFileDialog dialog = new OpenFileDialog() { Filter = filter };
            return dialog.ShowDialog() == true ? dialog.FileName : null;
        }

        public string[] OpenFiles(string filter)
        {
            OpenFileDialog dialog = new OpenFileDialog() { Filter = filter, Multiselect = true };
            return dialog.ShowDialog() == true ? dialog.FileNames : null;
        }

        public string SaveFile(string filter, string defaultFileName = null)
        {
            SaveFileDialog dialog = new SaveFileDialog() { Filter = filter };
            if (!string.IsNullOrEmpty(defaultFileName))
            {
                dialog.FileName = defaultFileName;
            }
            return dialog.ShowDialog() == true ? dialog.FileName : null;
        }

        public string OpenFolder()
        {
            OpenFolderDialog dialog = new OpenFolderDialog();
            return dialog.ShowDialog() == true ? dialog.FolderName : null;
        }
    }
}
