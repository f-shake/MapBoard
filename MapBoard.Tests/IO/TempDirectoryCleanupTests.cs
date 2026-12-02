using MapBoard.IO;
using MapBoard.Tests.TestInfrastructure;
using System.IO;
using Xunit;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// D38：临时目录/文件的清理helper。
    /// 端到端的“导出一次不再留残留”要真实地理数据库，属手测项（checklists/B6.md D7）；
    /// 这里钉住 helper 的语义，避免它自己成为新的泄漏点。
    /// </summary>
    public class TempDirectoryCleanupTests
    {
        [Fact]
        public void GetTempDir_CreatesExistingDirectory()
        {
            DirectoryInfo directory = PathUtility.GetTempDir();
            try
            {
                Assert.True(directory.Exists);
                Assert.StartsWith(Path.GetTempPath().TrimEnd(Path.DirectorySeparatorChar), directory.FullName);
            }
            finally
            {
                PathUtility.TryDeleteDirectory(directory);
            }
        }

        [Fact]
        public void TryDeleteDirectory_RemovesNestedContent()
        {
            using TestDirectory root = new TestDirectory();
            string nested = root.CreateDirectory("a/b");
            File.WriteAllText(Path.Combine(nested, "x.txt"), "内容");
            DirectoryInfo target = new DirectoryInfo(root.GetPath("a"));

            PathUtility.TryDeleteDirectory(target);

            Assert.False(Directory.Exists(target.FullName));
        }

        [Fact]
        public void TryDeleteDirectory_MissingDirectory_DoesNotThrow()
        {
            PathUtility.TryDeleteDirectory(new DirectoryInfo(Path.Combine(Path.GetTempPath(), "mapboard-not-exists-" + System.Guid.NewGuid().ToString("N"))));
            PathUtility.TryDeleteDirectory(null);
        }

        [Fact]
        public void TryDeleteFile_RemovesExistingFileAndIgnoresMissing()
        {
            using TestDirectory root = new TestDirectory();
            string path = root.CreateFile("temp.mbmpkg", "内容");

            PathUtility.TryDeleteFile(path);
            Assert.False(File.Exists(path));

            // 再删一次、以及传 null，都不应抛
            PathUtility.TryDeleteFile(path);
            PathUtility.TryDeleteFile(null);
        }
    }
}
