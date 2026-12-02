using System;
using System.Drawing;
using System.Drawing.Imaging;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using GdiPixelFormat = System.Drawing.Imaging.PixelFormat;

namespace MapBoard.Wpf.Imaging
{
    /// <summary>
    /// <see cref="BitmapSource"/> 与 GDI+ 位图之间的转换。
    /// </summary>
    /// <remarks>
    /// 放在 <c>MapBoard.Wpf</c> 而不是桌面端，是因为它是纯 WPF 图像逻辑、不依赖 ArcGIS 或任何窗口：
    /// 这样单测能直接调它（测试工程引用了 <c>MapBoard.Wpf</c>，但不引用桌面端程序集）。
    /// <para>
    /// 历史（B9 / D29）：原来这一步在 <c>GeoViewHelper.GetImageAsync</c> 里用
    /// <c>Marshal.AllocHGlobal</c> 申请非托管内存交给 GDI+ 当像素缓冲，然后**从不释放**——
    /// 每截一次图泄漏「宽×高×4」字节，而且返回的位图还引用着那块内存、调用方根本无法收尾。
    /// 现在改成托管数组 + 克隆，GDI+ 自己持有一份像素，调用方可以随时 Dispose。
    /// </para>
    /// </remarks>
    public static class BitmapSourceHelper
    {
        /// <summary>
        /// 把 <see cref="BitmapSource"/> 转成 GDI+ 位图，并按四个方向裁剪掉若干像素。
        /// </summary>
        /// <param name="bitmapSource">来源像素。若要在别的线程上调用，先把它 <c>Freeze()</c>。</param>
        /// <param name="cutLeft">左侧要裁掉的像素数。</param>
        /// <param name="cutTop">顶部要裁掉的像素数。</param>
        /// <param name="cutRight">右侧要裁掉的像素数。</param>
        /// <param name="cutBottom">底部要裁掉的像素数。</param>
        /// <returns>
        /// GDI+ 位图，像素格式为 <see cref="GdiPixelFormat.Format32bppPArgb"/>。像素数据由 GDI+ 自己持有一份，
        /// 不引用任何外部缓冲，因此调用方可以安全地跨线程使用、保存并 Dispose。
        /// </returns>
        /// <exception cref="ArgumentException">裁剪后的宽或高不为正。</exception>
        public static Bitmap ToBitmap(BitmapSource bitmapSource, int cutLeft, int cutTop, int cutRight, int cutBottom)
        {
            if (bitmapSource == null)
            {
                throw new ArgumentNullException(nameof(bitmapSource));
            }

            // GDI+ 这条路径一律按 32bppPArgb 建位图，所以源必须是 32 位；
            // 24 位（Bgr24 这类）的 stride 是 w*3，比 GDI+ 要求的 w*4 小，直接构造会越界读或抛
            // “Parameter is not valid”。先转一次格式，代价只是多一份像素拷贝。
            if (bitmapSource.Format != PixelFormats.Bgra32 && bitmapSource.Format != PixelFormats.Pbgra32)
            {
                bitmapSource = new FormatConvertedBitmap(bitmapSource, PixelFormats.Pbgra32, null, 0);
            }

            int width = bitmapSource.PixelWidth;
            int height = bitmapSource.PixelHeight;
            int stride = width * ((bitmapSource.Format.BitsPerPixel + 7) / 8);

            // 亚像素的裁剪量（例如 0.4）四舍五入后四个数可能都是 0，这时返回整图副本即可
            bool needCut = cutLeft != 0 || cutTop != 0 || cutRight != 0 || cutBottom != 0;
            int newWidth = width - cutLeft - cutRight;
            int newHeight = height - cutTop - cutBottom;
            if (newWidth <= 0 || newHeight <= 0)
            {
                throw new ArgumentException(
                    $"裁剪后的尺寸无效：{width}×{height} 的截图裁掉左 {cutLeft}、上 {cutTop}、右 {cutRight}、下 {cutBottom} 像素后为 {newWidth}×{newHeight}");
            }

            // 先拷到托管数组：不再申请非托管内存（D29 的泄漏点就是那块从不释放的非托管内存）
            byte[] pixels = new byte[height * stride];
            bitmapSource.CopyPixels(new Int32Rect(0, 0, width, height), pixels, stride, 0);

            // 托管数组不能直接交给 GDI+（句柄一释放就是野指针），所以先固定地址包一层，
            // 再克隆出 GDI+ 自己持有一份像素的副本；显式指定 PixelFormat，保证位图格式仍是 32bppPArgb
            Bitmap copy = null;
            GCHandle handle = GCHandle.Alloc(pixels, GCHandleType.Pinned);
            try
            {
                using var wrapped = new Bitmap(width, height, stride, GdiPixelFormat.Format32bppPArgb, handle.AddrOfPinnedObject());
                copy = wrapped.Clone(new Rectangle(0, 0, width, height), GdiPixelFormat.Format32bppPArgb);
            }
            finally
            {
                handle.Free();
            }

            if (!needCut)
            {
                return copy;
            }

            try
            {
                Bitmap cropped = new Bitmap(newWidth, newHeight, GdiPixelFormat.Format32bppPArgb);
                try
                {
                    using (Graphics graphics = Graphics.FromImage(cropped))
                    {
                        var rect = new Rectangle(0, 0, newWidth, newHeight);
                        graphics.DrawImage(copy, rect, cutLeft, cutTop, newWidth, newHeight, GraphicsUnit.Pixel);
                    }
                    return cropped;
                }
                catch
                {
                    cropped.Dispose();
                    throw;
                }
            }
            finally
            {
                copy.Dispose();
            }
        }
    }
}
