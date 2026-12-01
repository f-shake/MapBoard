using System;
using System.IO;

namespace MapBoard.IO
{
    /// <summary>
    /// 导出目标目录的准备。原则是“只创建、不删除”：用户选中的目录里可能有别的文件，
    /// 递归删除曾导致用户数据被清空（D04），因此这里绝不删除任何内容。
    /// </summary>
    internal static class DirectoryPreparation
    {
        /// <summary>
        /// 确保导出目录可用：不存在则创建；已存在的目录原样沿用；路径被同名文件占用则报错。
        /// </summary>
        public static void EnsureExportDirectory(string directory)
        {
            if (string.IsNullOrWhiteSpace(directory))
            {
                throw new ArgumentException("导出目录不能为空", nameof(directory));
            }

            string fullPath = Path.GetFullPath(directory);
            if (File.Exists(fullPath))
            {
                throw new IOException($"导出失败：目标路径“{fullPath}”已存在且不是文件夹");
            }
            if (!Directory.Exists(fullPath))
            {
                Directory.CreateDirectory(fullPath);
            }
        }
    }
}
