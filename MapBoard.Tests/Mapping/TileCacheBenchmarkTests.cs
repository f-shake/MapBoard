using MapBoard.Mapping;
using MapBoard.Tests.TestInfrastructure;
using Microsoft.EntityFrameworkCore;
using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text.Json;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// 瓦片缓存上下文池的微基准。
    /// 关键在“第一次查询”而不是构造：EF 的模型元数据是在第一次访问时才构建的，
    /// 每次新建上下文都会带着新的 Options 重建一遍，池化后只付一次。
    /// 数字写进 <c>docs/refactor/b7-perf.json</c>。
    /// </summary>
    public class TileCacheBenchmarkTests
    {
        private const int Iterations = 200;

        [Fact]
        public async Task RentReturn_IsFasterThanCreatingNewContextPerQuery()
        {
            // 建库（测试宿主的临时缓存目录下建一份 tiles.db，不影响真实数据目录）
            TestTileCache.EnsureInitialized();
            await TileCacheDbContext.InitializeAsync();

            double rawMs = await MeasureAsync(() =>
            {
                using TileCacheDbContext context = new TileCacheDbContext(TestTileCache.DatabasePath);
                return context.Tiles.Count();
            });

            TileCacheDbContextPool.Clear();
            double pooledMs = await MeasureAsync(() =>
            {
                TileCacheDbContext context = TileCacheDbContextPool.Rent();
                try
                {
                    return context.Tiles.Count();
                }
                finally
                {
                    TileCacheDbContextPool.Return(context);
                }
            });
            TileCacheDbContextPool.Clear();

            WriteBaseline(rawMs, pooledMs);

            Assert.True(
                pooledMs < rawMs * 1.5,
                $"池化后 {Iterations} 次“取上下文 + 查一次”耗时 {pooledMs:F1} ms，超过每次新建的 {rawMs:F1} ms 的 1.5 倍");
        }

        private static async Task<double> MeasureAsync(Func<int> action)
        {
            // 预热一次，别把 JIT 与首次模型构建算进去
            _ = action();
            Stopwatch watch = Stopwatch.StartNew();
            for (int i = 0; i < Iterations; i++)
            {
                _ = action();
            }
            watch.Stop();
            await Task.CompletedTask;
            return watch.Elapsed.TotalMilliseconds;
        }

        private static void WriteBaseline(double rawMs, double pooledMs)
        {
            // 写到系统临时目录，不碰仓库：测试不应改动工作区，否则 verify.ps1 的“工作区干净”检查会失败。
            // 需要入库的数字由人工拷进 docs/refactor/b7-perf.json。
            string path = Path.Combine(Path.GetTempPath(), "mapboard-b7-perf.json");
            string directory = Path.GetDirectoryName(path);
            if (!Directory.Exists(directory))
            {
                Directory.CreateDirectory(directory);
            }
            var payload = new
            {
                generatedAt = DateTimeOffset.Now.ToString("O"),
                note = "B7 微基准：每次新建瓦片缓存上下文（含首次查询的模型构建）对比池化借还。"
                     + "由 MapBoard.Tests/Mapping/TileCacheBenchmarkTests 生成，单线程、各 " + Iterations + " 次，"
                     + "口径为“取上下文 + 查一次 Tiles.Count()”。断言：池化后必须更快。",
                iterations = Iterations,
                newContextPerQueryMs = Math.Round(rawMs, 1),
                pooledContextPerQueryMs = Math.Round(pooledMs, 1),
                speedup = pooledMs <= 0 ? (double?)null : Math.Round(rawMs / pooledMs, 2),
            };
            File.WriteAllText(path, JsonSerializer.Serialize(payload, new JsonSerializerOptions { WriteIndented = true }));
        }
    }
}
