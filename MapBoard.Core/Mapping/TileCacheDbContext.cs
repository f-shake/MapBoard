using Microsoft.EntityFrameworkCore;
using System;
using System.Threading.Tasks;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 瓦片缓存的 EF 上下文。
    /// </summary>
    /// <remarks>
    /// B11.1 起数据库路径必须显式传入：缓存目录由组合根经 <see cref="TileCacheDbContextPool.Initialize"/>
    /// 注入，这里不再读 Core 的静态 <c>FolderPaths</c>。
    /// </remarks>
    public class TileCacheDbContext : DbContext
    {
        private readonly string dbPath;

        /// <summary>
        /// 用指定的数据库文件路径构造。
        /// </summary>
        public TileCacheDbContext(string dbPath)
        {
            if (string.IsNullOrEmpty(dbPath))
            {
                throw new ArgumentException("瓦片缓存数据库路径不能为空", nameof(dbPath));
            }
            this.dbPath = dbPath;
        }

        public DbSet<TileCacheEntity> Tiles { get; set; }

        /// <summary>
        /// 在已配置的缓存目录里建表（目录由组合根先建好）。
        /// </summary>
        public static async Task InitializeAsync()
        {
            using var db = new TileCacheDbContext(TileCacheDbContextPool.DatabasePath);
            await db.Database.EnsureCreatedAsync();
        }

        protected override void OnConfiguring(DbContextOptionsBuilder optionsBuilder)
        {
            optionsBuilder.UseSqlite($"Data Source={dbPath}");
        }

        protected override void OnModelCreating(ModelBuilder modelBuilder)
        {
            base.OnModelCreating(modelBuilder);
        }

        /// <summary>
        /// 清空瓦片表并压缩数据库。
        /// </summary>
        public static async Task ClearCacheAsync()
        {
            using TileCacheDbContext db = new TileCacheDbContext(TileCacheDbContextPool.DatabasePath);
            await db.Tiles.ExecuteDeleteAsync();
            await db.Database.ExecuteSqlRawAsync("VACUUM;");
        }
    }
}
