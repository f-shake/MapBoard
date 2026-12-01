using System;
using System.IO;

namespace MapBoard.Tests.TestInfrastructure
{
    /// <summary>
    /// 每个用例独立的临时目录，Dispose 时尽力清理（清理失败不影响用例结论）。
    /// </summary>
    public sealed class TestDirectory : IDisposable
    {
        public TestDirectory()
        {
            Path = System.IO.Path.Combine(System.IO.Path.GetTempPath(), "MapBoardTests", Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(Path);
        }

        /// <summary>
        /// 临时目录绝对路径
        /// </summary>
        public string Path { get; }

        public string GetPath(string relativePath)
        {
            return System.IO.Path.Combine(Path, relativePath);
        }

        public string CreateFile(string relativePath, string content)
        {
            string path = GetPath(relativePath);
            string directory = System.IO.Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(directory))
            {
                Directory.CreateDirectory(directory);
            }
            File.WriteAllText(path, content);
            return path;
        }

        public string CreateDirectory(string relativePath)
        {
            string path = GetPath(relativePath);
            Directory.CreateDirectory(path);
            return path;
        }

        public void Dispose()
        {
            try
            {
                if (Directory.Exists(Path))
                {
                    Directory.Delete(Path, true);
                }
            }
            catch
            {
                // 临时目录清理失败不应该让测试结果变红
            }
        }
    }
}
