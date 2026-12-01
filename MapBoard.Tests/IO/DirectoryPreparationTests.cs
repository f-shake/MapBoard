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
        public void 目录不存在时_自动创建()
        {
            using var directory = new TestDirectory();
            string target = directory.GetPath("不存在的子目录/导出");

            DirectoryPreparation.EnsureExportDirectory(target);

            Assert.True(Directory.Exists(target));
        }

        [Fact]
        public void 目录已存在且非空_内容保持原样()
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
        public void 路径被同名文件占用时_抛异常且不删文件()
        {
            using var directory = new TestDirectory();
            string target = directory.CreateFile("其实是文件", "文件内容");

            var exception = Assert.Throws<IOException>(() => DirectoryPreparation.EnsureExportDirectory(target));

            Assert.Contains("已存在且不是文件夹", exception.Message);
            Assert.True(File.Exists(target));
            Assert.Equal("文件内容", File.ReadAllText(target));
        }

        [Fact]
        public void 空路径_抛参数异常()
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
        public void 非法宽度_返回默认级别(double width)
        {
            Assert.Equal(OpenLayersViewport.DefaultZoom, OpenLayersViewport.ZoomFromWidth(width));
        }

        [Fact]
        public void 正常宽度_按对数换算()
        {
            // 1e8 宽 → log2(1) = 0 → 夹到最小级别 1
            Assert.Equal(OpenLayersViewport.MinZoom, OpenLayersViewport.ZoomFromWidth(1e8));
            // 1e7 宽 → log2(10) ≈ 3.32 → 3
            Assert.Equal(3, OpenLayersViewport.ZoomFromWidth(1e7));
        }

        [Fact]
        public void 极宽范围_夹到最小级别()
        {
            Assert.Equal(OpenLayersViewport.MinZoom, OpenLayersViewport.ZoomFromWidth(1e12));
        }

        [Fact]
        public void 极窄范围_夹到最大级别()
        {
            Assert.Equal(OpenLayersViewport.MaxZoom, OpenLayersViewport.ZoomFromWidth(1e-9));
        }

        [Theory]
        [InlineData(1e0)]
        [InlineData(1e5)]
        [InlineData(1e8)]
        [InlineData(1e-5)]
        public void 任意合法宽度_结果都在合法区间(double width)
        {
            int zoom = OpenLayersViewport.ZoomFromWidth(width);
            Assert.InRange(zoom, OpenLayersViewport.MinZoom, OpenLayersViewport.MaxZoom);
        }
    }
}
