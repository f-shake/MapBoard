using MapBoard.IO;
using System;
using System.Collections.Concurrent;
using System.Threading;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 瓦片缓存的 EF 上下文池。
    /// 原来每张瓦片、每轮刷盘都 <c>new</c> 一个上下文，等于每次都按模型重建一遍元数据；
    /// 池化后上下文被反复借用，路径也固定为 <c>FolderPaths.CachePath/tiles.db</c>。
    /// </summary>
    /// <remarks>
    /// 没有用 EF 自带的 <c>DbContextPool&lt;T&gt;</c>：那个类型是 internal，且需要 DI 容器才能在外部装配。
    /// 这里用一个自带容量上限的闲置栈——效果相同（上下文与模型元数据都被复用），
    /// 归还时清空跟踪状态，避免上一次的实体被下一次查询带上。
    /// </remarks>
    public static class TileCacheDbContextPool
    {
        /// <summary>
        /// 闲置上下文的上限。瓦片请求最多几路并发，32 足够吸收峰值。
        /// </summary>
        public const int PoolSize = 32;

        private static readonly ConcurrentBag<TileCacheDbContext> idle = new ConcurrentBag<TileCacheDbContext>();

        /// <summary>
        /// 闲置上下文数量。用原子计数而不是 <c>ConcurrentBag.Count</c>——后者是 O(n) 扫描，
        /// 且“先 Count 再 Add”不是原子的，并发归还时会让池超上限。
        /// </summary>
        private static int idleCount;

        /// <summary>
        /// 借一个上下文。用完必须 <see cref="Return"/>，否则池不回收。
        /// </summary>
        public static TileCacheDbContext Rent()
        {
            if (string.IsNullOrEmpty(FolderPaths.CachePath))
            {
                throw new InvalidOperationException("缓存目录尚未初始化");
            }
            if (idle.TryTake(out TileCacheDbContext context))
            {
                Interlocked.Decrement(ref idleCount);
                return context;
            }
            return new TileCacheDbContext();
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
