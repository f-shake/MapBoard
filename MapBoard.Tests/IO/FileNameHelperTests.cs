using MapBoard.IO;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.IO;
using Xunit;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// B4：本地实现替代 FzLib v2 的 <c>FileSystem.GetNoDuplicateFile</c>，行为必须逐字一致
    /// （序号从 2 开始、默认后缀 “ ({i})”、后缀缺占位符时抛 ArgumentException）。
    /// </summary>
    public class FileNameHelperTests
    {
        [Fact]
        public void GetNoDuplicateFile_NoExisting_ReturnsSamePath()
        {
            using var directory = new TestDirectory();
            string path = directory.GetPath("a.shp");

            string result = FileNameHelper.GetNoDuplicateFile(path);

            Assert.Equal(path, result);
            Assert.False(File.Exists(result));
        }

        [Fact]
        public void GetNoDuplicateFile_Existing_ReturnsSecond()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("a.shp", "x");

            string result = FileNameHelper.GetNoDuplicateFile(path);

            Assert.Equal(directory.GetPath("a (2).shp"), result);
            Assert.False(File.Exists(result));
        }

        [Fact]
        public void GetNoDuplicateFile_ExistingTwice_ReturnsThird()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("a.shp", "x");
            directory.CreateFile("a (2).shp", "x");

            string result = FileNameHelper.GetNoDuplicateFile(path);

            Assert.Equal(directory.GetPath("a (3).shp"), result);
        }

        [Fact]
        public void GetNoDuplicateFile_KeepsDirectoryAndExtension()
        {
            using var directory = new TestDirectory();
            directory.CreateDirectory("导出的图层");
            string path = directory.CreateFile("导出的图层/图层名.shp", "x");

            string result = FileNameHelper.GetNoDuplicateFile(path);

            Assert.Equal(Path.Combine(directory.Path, "导出的图层", "图层名 (2).shp"), result);
        }

        [Fact]
        public void GetNoDuplicateFile_NoExtension()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("a", "x");

            string result = FileNameHelper.GetNoDuplicateFile(path);

            Assert.Equal(directory.GetPath("a (2)"), result);
        }

        [Fact]
        public void GetNoDuplicateFile_CustomSuffixFormat()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("a.shp", "x");

            string result = FileNameHelper.GetNoDuplicateFile(path, "_{i}");

            Assert.Equal(directory.GetPath("a_2.shp"), result);
        }

        [Fact]
        public void GetNoDuplicateFile_SuffixWithoutPlaceholder_Throws()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("a.shp", "x");

            ArgumentException exception = Assert.Throws<ArgumentException>(
                () => FileNameHelper.GetNoDuplicateFile(path, "_copy"));

            Assert.Contains("{i}", exception.Message);
        }

        [Fact]
        public void GetNoDuplicateFile_DoesNotCreateAnyFile()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("a.shp", "x");

            string result = FileNameHelper.GetNoDuplicateFile(path);

            Assert.False(File.Exists(result));
            Assert.Single(Directory.GetFiles(directory.Path));
        }

        [Fact]
        public void GetNoDuplicateFile_CaseDifferingName_FollowsFileExistsSemantics()
        {
            using var directory = new TestDirectory();
            directory.CreateFile("A.shp", "x");
            string lowerCasePath = directory.GetPath("a.shp");

            string result = FileNameHelper.GetNoDuplicateFile(lowerCasePath);

            // 行为由 File.Exists 决定：Windows 视为同名 → 追加序号；其它平台原样返回
            if (OperatingSystem.IsWindows())
            {
                Assert.Equal(directory.GetPath("a (2).shp"), result);
            }
            else
            {
                Assert.Equal(lowerCasePath, result);
            }
        }
    }
}
