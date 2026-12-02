using System;
using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 底图瓦片缓存库的维护操作（设置页「清除缓存」「导入并合并缓存」）。
    /// </summary>
    /// <remarks>
    /// 实现要碰 EF Core 的 <c>TileCacheDbContext</c>（Core 里的 SQLite 库），
    /// 属于平台侧实现，放在 桌面端工程的 Services 里。
    /// </remarks>
    public interface ITileCacheService
    {
        /// <summary>
        /// 清空本机瓦片缓存。
        /// </summary>
        Task ClearAsync();

        /// <summary>
        /// 把另一个缓存数据库里当前库没有的瓦片合并进来。
        /// </summary>
        /// <param name="path">要导入的 SQLite 数据库路径。</param>
        /// <param name="progress">进度（0~1）。总数可能为 0，实现必须避免除零。</param>
        Task MergeImportAsync(string path, IProgress<double> progress);
    }
}
