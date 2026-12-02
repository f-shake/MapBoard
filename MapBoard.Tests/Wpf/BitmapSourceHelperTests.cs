using System;
using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using MapBoard.Wpf.Imaging;
using GdiColor = System.Drawing.Color;
using Xunit;

namespace MapBoard.Tests.Wpf
{
    /// <summary>
    /// D29 的像素路径回归：截图从 <see cref="BitmapSource"/> 转成 GDI+ 位图并裁剪。
    /// 这段逻辑从 <c>GeoViewHelper</c> 里抽到 <c>MapBoard.Wpf.Imaging.BitmapSourceHelper</c>，
    /// 才能在这个测试工程里直接调用（测试工程不引用桌面端程序集）。
    /// </summary>
    public class BitmapSourceHelperTests
    {
        private const int Width = 64;
        private const int Height = 48;

        private static readonly GdiColor TopLeft = GdiColor.FromArgb(255, 255, 0, 0);

        private static readonly GdiColor TopRight = GdiColor.FromArgb(255, 0, 255, 0);

        private static readonly GdiColor BottomLeft = GdiColor.FromArgb(255, 0, 0, 255);

        private static readonly GdiColor BottomRight = GdiColor.FromArgb(255, 255, 255, 0);

        /// <summary>
        /// 造一张四象限的图：左上红、右上绿、左下蓝、右下黄。全部不透明，预乘不改变分量。
        /// </summary>
        private static BitmapSource CreateQuadrantSource()
        {
            int stride = Width * 4;
            byte[] pixels = new byte[Height * stride];
            for (int y = 0; y < Height; y++)
            {
                for (int x = 0; x < Width; x++)
                {
                    GdiColor color = x < Width / 2
                        ? (y < Height / 2 ? TopLeft : BottomLeft)
                        : (y < Height / 2 ? TopRight : BottomRight);
                    int offset = y * stride + x * 4;
                    pixels[offset] = color.B;
                    pixels[offset + 1] = color.G;
                    pixels[offset + 2] = color.R;
                    pixels[offset + 3] = color.A;
                }
            }
            BitmapSource source = BitmapSource.Create(Width, Height, 96, 96, PixelFormats.Pbgra32, null, pixels, stride);
            source.Freeze();
            return source;
        }

        [Fact]
        public void ToBitmap_WithoutCut_KeepsSizeAndPixels()
        {
            using var bitmap = BitmapSourceHelper.ToBitmap(CreateQuadrantSource(), 0, 0, 0, 0);

            Assert.Equal(Width, bitmap.Width);
            Assert.Equal(Height, bitmap.Height);
            Assert.Equal(TopLeft.ToArgb(), bitmap.GetPixel(4, 4).ToArgb());
            Assert.Equal(TopRight.ToArgb(), bitmap.GetPixel(Width - 5, 4).ToArgb());
            Assert.Equal(BottomLeft.ToArgb(), bitmap.GetPixel(4, Height - 5).ToArgb());
            Assert.Equal(BottomRight.ToArgb(), bitmap.GetPixel(Width - 5, Height - 5).ToArgb());
        }

        [Fact]
        public void ToBitmap_CuttingLeft_ShiftsContent()
        {
            using var bitmap = BitmapSourceHelper.ToBitmap(CreateQuadrantSource(), Width / 2, 0, 0, 0);

            Assert.Equal(Width / 2, bitmap.Width);
            Assert.Equal(Height, bitmap.Height);
            // 左半被裁掉之后，原来的右上（绿）成了新的左上
            Assert.Equal(TopRight.ToArgb(), bitmap.GetPixel(2, 2).ToArgb());
            Assert.Equal(BottomRight.ToArgb(), bitmap.GetPixel(2, Height - 3).ToArgb());
        }

        [Fact]
        public void ToBitmap_CuttingFourSides_ShrinksByPixelCounts()
        {
            const int left = 8;
            const int top = 6;
            const int right = 8;
            const int bottom = 6;

            using var bitmap = BitmapSourceHelper.ToBitmap(CreateQuadrantSource(), left, top, right, bottom);

            Assert.Equal(Width - left - right, bitmap.Width);
            Assert.Equal(Height - top - bottom, bitmap.Height);
            // 四角对应原图的 (left,top)、(W-right-1,top)、(left,H-bottom-1)、(W-right-1,H-bottom-1)
            Assert.Equal(TopLeft.ToArgb(), bitmap.GetPixel(1, 1).ToArgb());
            Assert.Equal(TopRight.ToArgb(), bitmap.GetPixel(bitmap.Width - 2, 1).ToArgb());
            Assert.Equal(BottomLeft.ToArgb(), bitmap.GetPixel(1, bitmap.Height - 2).ToArgb());
            Assert.Equal(BottomRight.ToArgb(), bitmap.GetPixel(bitmap.Width - 2, bitmap.Height - 2).ToArgb());
        }

        [Theory]
        [InlineData(Width, 0, 0, 0)]      // 宽裁成 0
        [InlineData(0, Height, 0, 0)]     // 高裁成 0
        [InlineData(Width + 1, 0, 0, 0)]  // 宽裁成负
        [InlineData(0, Height + 1, 0, 0)] // 高裁成负
        public void ToBitmap_InvalidCropSize_ThrowsArgumentException(int cutLeft, int cutTop, int cutRight, int cutBottom)
        {
            ArgumentException ex = Assert.Throws<ArgumentException>(
                () => BitmapSourceHelper.ToBitmap(CreateQuadrantSource(), cutLeft, cutTop, cutRight, cutBottom));

            Assert.Contains("裁剪后的尺寸无效", ex.Message);
        }

        [Fact]
        public void ToBitmap_NonBgra32Source_IsConvertedInsteadOfOverreading()
        {
            // 24 位的 stride 是 w*3，比 GDI+ 按 32bppPArgb 建的位图要求的 w*4 小；
            // 直接拷进那条路径会越界读或抛 “Parameter is not valid”。
            int stride = Width * 3;
            byte[] pixels = new byte[Height * stride];
            for (int i = 0; i < pixels.Length; i += 3)
            {
                pixels[i] = 0x20;
                pixels[i + 1] = 0x80;
                pixels[i + 2] = 0xE0;
            }
            BitmapSource source = BitmapSource.Create(Width, Height, 96, 96, PixelFormats.Bgr24, null, pixels, stride);
            source.Freeze();

            using var bitmap = BitmapSourceHelper.ToBitmap(source, 0, 0, 0, 0);

            Assert.Equal(Width, bitmap.Width);
            Assert.Equal(Height, bitmap.Height);
            Assert.Equal(0xE0, bitmap.GetPixel(1, 1).R);
            Assert.Equal(0x80, bitmap.GetPixel(1, 1).G);
            Assert.Equal(0x20, bitmap.GetPixel(1, 1).B);
        }
        [Fact]
        public void ToBitmap_NullSource_ThrowsArgumentNullException()
        {
            Assert.Throws<ArgumentNullException>(
                () => BitmapSourceHelper.ToBitmap(null, 0, 0, 0, 0));
        }
    }
}
