using MapBoard.Mapping;
using System;
using System.IO;

namespace MapBoard.Tests.TestInfrastructure
{
    /// <summary>
    /// 瓦片缓存测试共用的临时缓存目录。
    /// </summary>
    /// <remarks>
    /// B11.1 起 <see cref="TileCacheDbContextPool"/> 的缓存目录由组合根注入（不再读 Core 的静态路径），
    /// 测试必须自己先 <see cref="TileCacheDbContextPool.Initialize"/> 一次；否则 Rent 会明确抛“尚未初始化”。
    /// 这里统一放一个 %TEMP% 下的目录，保证测试不碰真实用户目录。
    /// </remarks>
    public static class TestTileCache
    {
        private static readonly object Sync = new object();

        private static string cacheDirectory;

        /// <summary>
        /// 临时缓存目录（首次访问时创建并配置池）。
        /// </summary>
        public static string CacheDirectory
        {
            get
            {
                lock (Sync)
                {
                    if (cacheDirectory == null)
                    {
                        cacheDirectory = Path.Combine(Path.GetTempPath(), "MapBoardTests", "tile-cache");
                        Directory.CreateDirectory(cacheDirectory);
                        TileCacheDbContextPool.Initialize(cacheDirectory);
                    }
                    return cacheDirectory;
                }
            }
        }

        /// <summary>
        /// 缓存数据库文件路径。
        /// </summary>
        public static string DatabasePath => Path.Combine(CacheDirectory, "tiles.db");

        /// <summary>
        /// 确保池已配置（可重复调用）。
        /// </summary>
        public static void EnsureInitialized()
        {
            _ = CacheDirectory;
        }
    }
}
