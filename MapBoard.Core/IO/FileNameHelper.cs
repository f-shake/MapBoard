using System;
using System.IO;

namespace MapBoard.IO
{
    /// <summary>
    /// 文件命名相关
    /// </summary>
    internal static class FileNameHelper
    {
        /// <summary>
        /// 如果目标文件已存在，则在文件名后追加序号，直到得到一个不存在的路径。
        /// </summary>
        /// <param name="path">期望的路径</param>
        /// <param name="suffixFormat">序号后缀格式，必须包含 <c>{i}</c> 占位符</param>
        /// <returns>不存在同名文件的路径；<paramref name="path"/> 本身不存在时原样返回</returns>
        /// <remarks>
        /// 行为与 FzLib v2 的 <c>FzLib.IO.FileSystem.GetNoDuplicateFile</c> 逐字一致：
        /// 序号从 2 开始（不是从 1），默认后缀为 “ ({i})”，因此已存在 a.shp 时得到 “a (2).shp”。
        /// </remarks>
        public static string GetNoDuplicateFile(string path, string suffixFormat = " ({i})")
        {
            if (!File.Exists(path))
            {
                return path;
            }
            if (!suffixFormat.Contains("{i}"))
            {
                throw new ArgumentException("后缀应包含“{i}”以表示索引");
            }
            int i = 2;
            string directoryName = Path.GetDirectoryName(path);
            string fileNameWithoutExtension = Path.GetFileNameWithoutExtension(path);
            string fileExtension = Path.GetExtension(path);
            while (true)
            {
                string newName = Path.Combine(directoryName, $"{fileNameWithoutExtension}{suffixFormat.Replace("{i}", i.ToString())}{fileExtension}");
                if (!File.Exists(newName))
                {
                    return newName;
                }
                i++;
            }
        }
    }
}
