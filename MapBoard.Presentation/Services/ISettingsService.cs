using System.Collections.Generic;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 设置的读写入口。ViewModel 不直接碰 `Config.Instance`，否则单测里没法替换。
    /// </summary>
    /// <remarks>
    /// 只暴露本批（B6）真正用到的成员；后续批次按需增加，不预留“以后可能要用”的成员。
    /// </remarks>
    public interface ISettingsService
    {
        /// <summary>
        /// 缓冲区分析的历史距离（升序，单位与当前坐标系一致）。
        /// </summary>
        IList<double> BufferDistances { get; set; }

        /// <summary>
        /// 列表是否使用平滑滚动。
        /// </summary>
        bool SmoothScroll { get; }

        /// <summary>
        /// 立即把设置落盘。
        /// </summary>
        void Save();
    }
}

