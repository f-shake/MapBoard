using MapBoard.IO;
using MapBoard.IO.Formats;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.IO;
using Xunit;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// D04：导出目录准备只创建、不删除。
    /// </summary>
    public class DirectoryPreparationTests
    {
        [Fact]
        public void EnsureExportDirectory_CreatesMissingDirectory()
        {
            using var directory = new TestDirectory();
            string target = directory.GetPath("不存在的子目录/导出");

            DirectoryPreparation.EnsureExportDirectory(target);

            Assert.True(Directory.Exists(target));
        }

        [Fact]
        public void EnsureExportDirectory_KeepsExistingContent()
        {
            using var directory = new TestDirectory();
            string target = directory.CreateDirectory("已有目录");
            File.WriteAllText(Path.Combine(target, "用户的重要文件.txt"), "不能删");
            Directory.CreateDirectory(Path.Combine(target, "用户的子目录"));

            DirectoryPreparation.EnsureExportDirectory(target);

            Assert.True(File.Exists(Path.Combine(target, "用户的重要文件.txt")));
            Assert.True(Directory.Exists(Path.Combine(target, "用户的子目录")));
            Assert.Equal("不能删", File.ReadAllText(Path.Combine(target, "用户的重要文件.txt")));
        }

        [Fact]
        public void EnsureExportDirectory_WhenPathIsFile_ThrowsAndKeepsFile()
        {
            using var directory = new TestDirectory();
            string target = directory.CreateFile("其实是文件", "文件内容");

            var exception = Assert.Throws<IOException>(() => DirectoryPreparation.EnsureExportDirectory(target));

            Assert.Contains("已存在且不是文件夹", exception.Message);
            Assert.True(File.Exists(target));
            Assert.Equal("文件内容", File.ReadAllText(target));
        }

        [Fact]
        public void EnsureExportDirectory_EmptyPath_ThrowsArgumentException()
        {
            _ = Assert.Throws<ArgumentException>(() => DirectoryPreparation.EnsureExportDirectory(" "));
        }
    }

    /// <summary>
    /// D37：OpenLayers 视口缩放的纯函数换算。
    /// </summary>
    public class OpenLayersViewportTests
    {
        [Theory]
        [InlineData(0)]
        [InlineData(-1)]
        [InlineData(-1e9)]
        [InlineData(double.NaN)]
        [InlineData(double.PositiveInfinity)]
        [InlineData(double.NegativeInfinity)]
        public void ZoomFromWidth_InvalidWidth_ReturnsDefault(double width)
        {
            Assert.Equal(OpenLayersViewport.DefaultZoom, OpenLayersViewport.ZoomFromWidth(width));
        }

        [Fact]
        public void ZoomFromWidth_NormalWidth_UsesLogScale()
        {
            // 1e8 宽 → log2(1) = 0 → 夹到最小级别 1
            Assert.Equal(OpenLayersViewport.MinZoom, OpenLayersViewport.ZoomFromWidth(1e8));
            // 1e7 宽 → log2(10) ≈ 3.32 → 3
            Assert.Equal(3, OpenLayersViewport.ZoomFromWidth(1e7));
        }

        [Fact]
        public void ZoomFromWidth_VeryWide_ClampsToMinZoom()
        {
            Assert.Equal(OpenLayersViewport.MinZoom, OpenLayersViewport.ZoomFromWidth(1e12));
        }

        [Fact]
        public void ZoomFromWidth_VeryNarrow_ClampsToMaxZoom()
        {
            Assert.Equal(OpenLayersViewport.MaxZoom, OpenLayersViewport.ZoomFromWidth(1e-9));
        }

        [Theory]
        [InlineData(1e0)]
        [InlineData(1e5)]
        [InlineData(1e8)]
        [InlineData(1e-5)]
        public void ZoomFromWidth_AnyValidWidth_StaysInRange(double width)
        {
            int zoom = OpenLayersViewport.ZoomFromWidth(width);
            Assert.InRange(zoom, OpenLayersViewport.MinZoom, OpenLayersViewport.MaxZoom);
        }
    }
}
