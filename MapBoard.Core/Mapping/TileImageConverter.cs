using System;
using System.Threading.Tasks;

namespace MapBoard.Mapping
{
    /// <summary>
    /// 非通用格式瓦片（WebP 等）转 PNG 的平台钩子。
    /// 桌面端走 Magick.NET；安卓端由 MAUI 启动时注册系统 Bitmap 实现，
    /// 这样 Core 不需要引入任何图像库（ImageSharp 已因许可证与已知漏洞被移除）。
    /// </summary>
    public static class TileImageConverter
    {
        /// <summary>
        /// 转换实现。为 null 或返回 null 时，调用方回退为原始字节
        /// </summary>
        public static Func<byte[], Task<byte[]>> ConvertToPngAsync { get; set; }
    }
}