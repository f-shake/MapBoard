using System;
using System.IO;

namespace MapBoard.Tests.TestInfrastructure
{
    /// <summary>
    /// 仓库路径解析。若干测试要读源码或工程文件，不能只依赖当前工作目录。
    /// </summary>
    public static class RepositoryPaths
    {
        /// <summary>
        /// 向上找到含解决方案文件的仓库根目录。
        /// </summary>
        public static string Root { get; } = FindRoot();

        /// <summary>
        /// 组合仓库内的相对路径。
        /// </summary>
        public static string Combine(params string[] parts)
        {
            return Path.Combine([Root, .. parts]);
        }

        private static string FindRoot()
        {
            DirectoryInfo directory = new DirectoryInfo(AppContext.BaseDirectory);
            while (directory != null)
            {
                if (File.Exists(Path.Combine(directory.FullName, "地图画板.sln")))
                {
                    return directory.FullName;
                }
                directory = directory.Parent;
            }
            throw new InvalidOperationException("找不到仓库根目录（向上找不到 地图画板.sln）");
        }
    }
}
