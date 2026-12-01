using MapBoard.Wpf.Program;
using System;
using System.IO;
using System.Linq;
using System.Reflection;
using Xunit;

namespace MapBoard.Tests.Dependencies
{
    /// <summary>
    /// B5 的客观闸门：界面层不得再引用任何闭源 DLL，并且真的用上了 iNKORE。
    /// 两条腿：① `MapBoard.Wpf` 程序集自身的引用表；② `MapBoard.UI` 工程文件里不再有旧 DLL 的
    /// `<Reference>` / 旧 UI 库包（测试工程不引用 UI 程序集，只能查工程文件——见下）。
    /// </summary>
    public class WpfLayerDependencyTests
    {
        private static readonly Assembly LayerAssembly = typeof(SingleInstance).Assembly;

        private static string[] GetReferenceNames()
        {
            return LayerAssembly.GetReferencedAssemblies()
                .Select(p => p.Name)
                .Where(p => p != null)
                .ToArray();
        }

        /// <summary>
        /// 从测试输出目录往上找仓库根（含 `地图画板.sln` 的目录）
        /// </summary>
        /// <remarks>
        /// 只在“输出目录位于仓库内”时成立。把测试输出整个拷到仓库外（例如
        /// `AGENTS.md` 里记的应急跑法：复制到 `C:\Running\` 再 `dotnet vstest`）时，
        /// 这两个工程文件断言会抛 `DirectoryNotFoundException` —— 属已知限制，
        /// 那种跑法的目的是绕开完整性标签，不是验依赖面。
        /// </remarks>
        private static DirectoryInfo FindRepositoryRoot()
        {
            DirectoryInfo dir = new DirectoryInfo(AppContext.BaseDirectory);
            while (dir != null)
            {
                if (File.Exists(Path.Combine(dir.FullName, "地图画板.sln")))
                {
                    return dir;
                }
                dir = dir.Parent;
            }
            throw new DirectoryNotFoundException("未能从测试输出目录向上找到包含 地图画板.sln 的仓库根");
        }

        [Fact]
        public void Assembly_IsNamedMapBoardWpf()
        {
            Assert.Equal("MapBoard.Wpf", LayerAssembly.GetName().Name);
        }

        [Theory]
        [InlineData("FzCoreLib.Windows")]
        [InlineData("ModernWpf.FzExtension")]
        [InlineData("ModernWpf")]
        [InlineData("FzStandardLib")]
        public void Assembly_DoesNotReferenceClosedSourceLibraries(string legacyAssemblyName)
        {
            Assert.DoesNotContain(legacyAssemblyName, GetReferenceNames());
        }

        [Fact]
        public void Assembly_ReferencesInkoreModern()
        {
            Assert.Contains("iNKORE.UI.WPF.Modern", GetReferenceNames());
        }

        [Fact]
        public void Assembly_HasNoTypesInLegacyNamespaces()
        {
            string[] legacyPrefixes = { "FzLib.WPF", "FzLib.Program", "ModernWpf" };

            string[] offenders = LayerAssembly.GetTypes()
                .Select(p => p.FullName ?? string.Empty)
                .Where(name => legacyPrefixes.Any(prefix =>
                    name.Equals(prefix, StringComparison.Ordinal) ||
                    name.StartsWith(prefix + ".", StringComparison.Ordinal)))
                .ToArray();

            Assert.Empty(offenders);
        }

        [Fact]
        public void AllTypesAreUnderTheMapBoardWpfNamespace()
        {
            // 搬迁后每个类型都必须在 MapBoard.Wpf 命名空间下；有例外说明还有没改干净的旧代码。
            // 例外：WPF 生成的 XamlGeneratedNamespace.GeneratedInternalTypeHelper 与编译器生成的闭包类型。
            string[] offenders = LayerAssembly.GetTypes()
                .Select(p => p.FullName ?? string.Empty)
                .Where(name => !name.StartsWith("MapBoard.Wpf", StringComparison.Ordinal))
                .Where(name => !name.StartsWith("XamlGeneratedNamespace.", StringComparison.Ordinal))
                .Where(name => !name.StartsWith("<", StringComparison.Ordinal))
                .ToArray();

            Assert.Empty(offenders);
        }

        [Fact]
        public void UiProjectFile_NoLongerReferencesClosedSourceLibraries()
        {
            string projectFile = Path.Combine(
                FindRepositoryRoot().FullName, "MapBoard.UI", "MapBoard.UI.csproj");
            Assert.True(File.Exists(projectFile), $"找不到工程文件：{projectFile}");

            string content = File.ReadAllText(projectFile);

            Assert.DoesNotContain("FzCoreLib.Windows", content, StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain("ModernWpf.FzExtension", content, StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain("FzStandardLib", content, StringComparison.OrdinalIgnoreCase);
            Assert.DoesNotContain("ModernWpfUI", content, StringComparison.OrdinalIgnoreCase);
            Assert.Contains("iNKORE.UI.WPF.Modern", content, StringComparison.Ordinal);
        }

        [Fact]
        public void UiProjectFile_ReferencesTheWpfLayerProject()
        {
            string projectFile = Path.Combine(
                FindRepositoryRoot().FullName, "MapBoard.UI", "MapBoard.UI.csproj");

            string content = File.ReadAllText(projectFile);

            Assert.Contains("MapBoard.Wpf.csproj", content, StringComparison.Ordinal);
        }
    }
}
