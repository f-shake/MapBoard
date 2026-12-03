using System;
using System.IO;

namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 地图包目录里的一个 <c>.mbmpkg</c> 文件。
    /// </summary>
    /// <remarks>
    /// 迁移前用的是安卓端的 <c>SimpleFile</c>，它在 MAUI 工程里、共享层的 ViewModel 引用不到；
    /// 本批删掉了那个类型，这里定义一份只读的文件信息，形状与列表模板需要的字段一致。
    /// </remarks>
    public sealed class PackageFileInfo
    {
        public PackageFileInfo(string path)
        {
            if (string.IsNullOrEmpty(path))
            {
                throw new ArgumentNullException(nameof(path));
            }

            FileInfo file = new(path);
            FullName = file.FullName;
            Length = file.Length;
            Name = Path.GetFileNameWithoutExtension(FullName);
            Time = file.LastWriteTime;
        }

        /// <summary>
        /// 完整路径。
        /// </summary>
        public string FullName { get; }

        /// <summary>
        /// 不含扩展名的文件名。
        /// </summary>
        public string Name { get; }

        /// <summary>
        /// 文件大小（字节）。
        /// </summary>
        public long Length { get; }

        /// <summary>
        /// 最后修改时间。
        /// </summary>
        public DateTime Time { get; }
    }
}
