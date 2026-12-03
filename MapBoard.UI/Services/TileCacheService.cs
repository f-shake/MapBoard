using MapBoard.IO;
using MapBoard.Mapping;
using MapBoard.Presentation.Services;
using System;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="ITileCacheService"/> 的桌面实现：直接操作 Core 里的 <see cref="TileCacheDbContext"/>。
    /// </summary>
    /// <remarks>
    /// 合并逻辑从 <c>SettingDialog.ImportCachesButton_Click</c> 原样搬来：按 <c>TileUrl</c> 去重，
    /// 每 100 条落一次盘；进度分母为 0 时不再计算比例（迁移前会得到 <c>NaN</c>）。
    /// B11.1：数据库路径改由注入的目录集合给出，不再读 Core 的静态路径。
    /// </remarks>
    public sealed class TileCacheService : ITileCacheService
    {
        private readonly IFolderPaths paths;

        public TileCacheService(IFolderPaths paths)
        {
            this.paths = paths ?? throw new ArgumentNullException(nameof(paths));
        }

        private string DatabasePath => Path.Combine(paths.CachePath, "tiles.db");

        /// <inheritdoc />
        public Task ClearAsync()
        {
            return TileCacheDbContext.ClearCacheAsync();
        }

        /// <inheritdoc />
        public Task MergeImportAsync(string path, IProgress<double> progress)
        {
            if (path == null)
            {
                throw new ArgumentNullException(nameof(path));
            }
            return Task.Run(() =>
            {
                using var current = new TileCacheDbContext(DatabasePath);
                using var imported = new TileCacheDbContext(path);

                var currentUrls = current.Tiles.Select(p => p.TileUrl).ToHashSet();
                int count = imported.Tiles.Count();
                int index = 0;
                foreach (var tile in imported.Tiles)
                {
                    index++;
                    if (count > 0)
                    {
                        progress?.Report(1.0 * index / count);
                    }
                    if (!currentUrls.Contains(tile.TileUrl))
                    {
                        tile.Id = 0;
                        current.Tiles.Add(tile);
                    }
                    if (index % 100 == 0)
                    {
                        current.SaveChanges();
                    }
                }
                current.SaveChanges();
            });
        }
    }
}
