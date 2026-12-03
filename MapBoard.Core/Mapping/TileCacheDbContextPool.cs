using System;
using System.Collections.Concurrent;
using System.IO;
using System.Threading;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 瓦片缓存的 EF 上下文池。
    /// 原来每张瓦片、每轮刷盘都 <c>new</c> 一个上下文，等于每次都按模型重建一遍元数据；
    /// 池化后上下文被反复借用，数据库路径由组合根经 <see cref="Initialize"/> 注入一次。
    /// </summary>
    /// <remarks>
    /// 没有用 EF 自带的 <c>DbContextPool&lt;T&gt;</c>：那个类型是 internal，且需要 DI 容器才能在外部装配。
    /// 这里用一个自带容量上限的闲置栈——效果相同（上下文与模型元数据都被复用），
    /// 归还时清空跟踪状态，避免上一次的实体被下一次查询带上。
    /// B11.1 之前路径读 Core 的静态 <c>FolderPaths</c>；现在改成一次性注入，
    /// 保留静态池门面的生命周期（不让瓦片图层持有额外依赖）。
    /// </remarks>
    public static class TileCacheDbContextPool
    {
        /// <summary>
        /// 闲置上下文的上限。瓦片请求最多几路并发，32 足够吸收峰值。
        /// </summary>
        public const int PoolSize = 32;

        private static readonly ConcurrentBag<TileCacheDbContext> idle = new ConcurrentBag<TileCacheDbContext>();

        private static string cachePath;

        /// <summary>
        /// 闲置上下文数量。用原子计数而不是 <c>ConcurrentBag.Count</c>——后者是 O(n) 扫描，
        /// 且“先 Count 再 Add”不是原子的，并发归还时会让池超上限。
        /// </summary>
        private static int idleCount;

        /// <summary>
        /// 配置缓存目录（组合根在启动早期调用一次；目录须已创建）。
        /// 必须在任何瓦片图层创建之前调用，否则 <see cref="Rent"/> 会抛出“尚未初始化”。
        /// </summary>
        public static void Initialize(string cachePath)
        {
            if (string.IsNullOrEmpty(cachePath))
            {
                throw new ArgumentException("瓦片缓存目录不能为空", nameof(cachePath));
            }
            TileCacheDbContextPool.cachePath = cachePath;
        }

        /// <summary>
        /// 缓存数据库文件的完整路径。
        /// </summary>
        internal static string DatabasePath
        {
            get
            {
                string path = cachePath;
                if (string.IsNullOrEmpty(path))
                {
                    throw new InvalidOperationException("瓦片缓存目录尚未初始化");
                }
                return Path.Combine(path, "tiles.db");
            }
        }

        /// <summary>
        /// 借一个上下文。用完必须 <see cref="Return"/>，否则池不回收。
        /// </summary>
        public static TileCacheDbContext Rent()
        {
            // 先取一次路径：未初始化时要在借出上下文之前抛，而不是让上下文晚些才失败
            string databasePath = DatabasePath;
            if (idle.TryTake(out TileCacheDbContext context))
            {
                Interlocked.Decrement(ref idleCount);
                return context;
            }
            return new TileCacheDbContext(databasePath);
        }

        /// <summary>
        /// 归还一个上下文。先清空跟踪状态，再决定回收还是释放。
        /// </summary>
        public static void Return(TileCacheDbContext context)
        {
            if (context == null)
            {
                return;
            }
            context.ChangeTracker.Clear();
            if (Interlocked.Increment(ref idleCount) <= PoolSize)
            {
                idle.Add(context);
            }
            else
            {
                Interlocked.Decrement(ref idleCount);
                context.Dispose();
            }
        }

        /// <summary>
        /// 清空池并释放其中所有上下文。仅供测试与退出时使用。
        /// </summary>
        public static void Clear()
        {
            while (idle.TryTake(out TileCacheDbContext context))
            {
                Interlocked.Decrement(ref idleCount);
                context.Dispose();
            }
            Interlocked.Exchange(ref idleCount, 0);
        }
    }
}
