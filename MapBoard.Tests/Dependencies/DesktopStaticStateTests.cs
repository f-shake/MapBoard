using MapBoard.Tests.TestInfrastructure;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Dependencies
{
    /// <summary>
    /// B11.1 的桌面静态访问点守卫：服务定位、设置单例、全局路径类都不允许再出现在源码里。
    /// </summary>
    /// <remarks>
    /// 用源码文本断言而不是反射：这些类型（或被删除的类）在测试宿主里引用不到；
    /// 断言的是“代码里不再出现这些调用点”。只检查非注释行——注释里说明历史不算违规。
    /// </remarks>
    public class DesktopStaticStateTests
    {
        private static readonly string[] SourceRoots =
        [
            "MapBoard.UI",
            "MapBoard.Presentation",
            "MapBoard.Core",
            "MapBoard.MAUI",
        ];

        /// <summary>
        /// 不允许再出现的静态访问点 token。
        /// </summary>
        [Theory]
        [InlineData("AppServices")]
        [InlineData("Config.Instance")]
        [InlineData("FolderPaths.")]
        public void Sources_MustNotUseStaticEntryPoints(string forbiddenToken)
        {
            // 负向后行断言：只匹配独立的标识符前缀，DesktopFolderPaths.xxx 不会被误判
            var pattern = new System.Text.RegularExpressions.Regex(
                $"(?<![A-Za-z0-9_]){System.Text.RegularExpressions.Regex.Escape(forbiddenToken)}");
            var violations = new List<string>();

            foreach (string root in SourceRoots)
            {
                string directory = Path.Combine(RepositoryPaths.Root, root);
                foreach (string file in Directory.EnumerateFiles(directory, "*.cs", SearchOption.AllDirectories))
                {
                    if (IsBuildOutput(file))
                    {
                        continue;
                    }
                    foreach ((string line, int number) in ReadCodeLines(file))
                    {
                        if (pattern.IsMatch(line))
                        {
                            violations.Add($"{Path.GetRelativePath(RepositoryPaths.Root, file)}:{number}");
                        }
                    }
                }
            }

            Assert.True(violations.Count == 0,
                $"源码里仍有静态访问点 {forbiddenToken}：{string.Join("、", violations)}");
        }

        [Fact]
        public void ObsoleteStaticEntryClasses_MustBeDeleted()
        {
            Assert.False(File.Exists(Path.Combine(RepositoryPaths.Root, "MapBoard.UI", "Services", "AppServices.cs")),
                "MapBoard.UI/Services/AppServices.cs 应已删除（改用构造注入/宿主转交）");
            Assert.False(File.Exists(Path.Combine(RepositoryPaths.Root, "MapBoard.Core", "IO", "FolderPaths.cs")),
                "MapBoard.Core/IO/FolderPaths.cs 应已删除（改用 IFolderPaths 实例注入）");
        }

        [Fact]
        public void Xaml_MustNotUseStaticSettingsOrExtensionLists()
        {
            string[] forbidden = ["Config.Instance", "ExtensionUtility."];
            var violations = new List<string>();

            foreach (string root in SourceRoots)
            {
                string directory = Path.Combine(RepositoryPaths.Root, root);
                foreach (string file in Directory.EnumerateFiles(directory, "*.xaml", SearchOption.AllDirectories))
                {
                    if (IsBuildOutput(file))
                    {
                        continue;
                    }
                    string text = File.ReadAllText(file);
                    foreach (string token in forbidden)
                    {
                        if (text.Contains(token, StringComparison.Ordinal))
                        {
                            violations.Add($"{Path.GetRelativePath(RepositoryPaths.Root, file)}（{token}）");
                        }
                    }
                }
            }

            Assert.True(violations.Count == 0,
                $"XAML 里仍有静态访问点：{string.Join("、", violations)}");
        }

        private static bool IsBuildOutput(string file)
        {
            return file.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}")
                || file.Contains($"{Path.DirectorySeparatorChar}bin{Path.DirectorySeparatorChar}");
        }

        private static IEnumerable<(string Line, int Number)> ReadCodeLines(string file)
        {
            string[] lines = File.ReadAllLines(file);
            for (int i = 0; i < lines.Length; i++)
            {
                string trimmed = lines[i].TrimStart();
                if (trimmed.StartsWith("//", StringComparison.Ordinal)
                    || trimmed.StartsWith("*", StringComparison.Ordinal)
                    || trimmed.StartsWith("/*", StringComparison.Ordinal))
                {
                    continue;
                }
                yield return (lines[i], i + 1);
            }
        }
    }
}
