using MapBoard.Mapping;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.Collections.Generic;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// 瓦片缓存上下文池：借还要复用同一个实例，归还时清空跟踪状态，超限或清空时释放。
    /// </summary>
    public class TileCachePoolTests
    {
        public TileCachePoolTests()
        {
            // B11.1：缓存目录改由组合根注入，测试必须自己先配置池
            TestTileCache.EnsureInitialized();
        }

        [Fact]
        public void RentAndReturn_ReusesSameContext()
        {
            TileCacheDbContextPool.Clear();

            TileCacheDbContext first = TileCacheDbContextPool.Rent();
            TileCacheDbContextPool.Return(first);
            TileCacheDbContext second = TileCacheDbContextPool.Rent();

            Assert.Same(first, second);
            TileCacheDbContextPool.Return(second);
            TileCacheDbContextPool.Clear();
        }

        [Fact]
        public void Return_Null_IsIgnored()
        {
            TileCacheDbContextPool.Return(null);
        }

        [Fact]
        public void Return_BeyondCapacity_DisposesInsteadOfGrowing()
        {
            TileCacheDbContextPool.Clear();
            List<TileCacheDbContext> contexts = new List<TileCacheDbContext>();
            for (int i = 0; i <= TileCacheDbContextPool.PoolSize; i++)
            {
                contexts.Add(new TileCacheDbContext(TestTileCache.DatabasePath));
            }

            foreach (TileCacheDbContext context in contexts)
            {
                TileCacheDbContextPool.Return(context);
            }

            // 第 PoolSize+1 个超出容量，应被释放（池不再无限增长）
            Assert.Throws<ObjectDisposedException>(() => contexts[contexts.Count - 1].Tiles.Count());

            TileCacheDbContextPool.Clear();
        }

        [Fact]
        public void Clear_EmptiesThePool()
        {
            TileCacheDbContext context = TileCacheDbContextPool.Rent();
            TileCacheDbContextPool.Return(context);
            TileCacheDbContextPool.Clear();

            TileCacheDbContext next = TileCacheDbContextPool.Rent();
            Assert.NotSame(context, next);
            TileCacheDbContextPool.Return(next);
            TileCacheDbContextPool.Clear();
        }
    }
}
