using System;
using System.IO;
using System.Linq;
using System.Reflection;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 共享层的依赖边界：不能反向引用 WPF/MAUI，也不能直接操纵 ArcGIS 的运行时对象。
    /// </summary>
    /// <remarks>
    /// 反过来，它必须被桌面端引用——否则 ViewModel 就成了没人用的摆设。
    /// </remarks>
    public class PresentationDependencyTests
    {
        private static string FindRepositoryRoot()
        {
            DirectoryInfo directory = new DirectoryInfo(AppContext.BaseDirectory);
            while (directory != null)
            {
                if (File.Exists(Path.Combine(directory.FullName, "地图画板.sln")))
                {
                    return directory.FullName;
                }
                directory = directory.Parent;
            }
            throw new InvalidOperationException("找不到仓库根目录（向上找不到 地图画板.sln）");
        }

        private static string ReadCsproj(string project)
        {
            return File.ReadAllText(Path.Combine(FindRepositoryRoot(), project, project + ".csproj"));
        }

        [Fact]
        public void PresentationProject_DoesNotUseWpfOrMaui()
        {
            string csproj = ReadCsproj("MapBoard.Presentation");

            Assert.DoesNotContain("UseWPF", csproj);
            Assert.DoesNotContain("UseMaui", csproj);
            Assert.DoesNotContain("net10.0-windows", csproj);
            Assert.DoesNotContain("net10.0-android", csproj);
            Assert.DoesNotContain("Microsoft.Maui", csproj);
            Assert.DoesNotContain("iNKORE", csproj);
        }

        [Fact]
        public void PresentationProject_DoesNotReferenceUiOrWpfProjects()
        {
            string csproj = ReadCsproj("MapBoard.Presentation");

            Assert.DoesNotContain("MapBoard.UI.csproj", csproj);
            Assert.DoesNotContain("MapBoard.Wpf.csproj", csproj);
            Assert.DoesNotContain("MapBoard.MAUI.csproj", csproj);
            Assert.Contains("MapBoard.Core.csproj", csproj);
            Assert.Contains("MapBoard.Model.csproj", csproj);
        }

        [Fact]
        public void UiProject_ReferencesPresentation()
        {
            Assert.Contains("MapBoard.Presentation.csproj", ReadCsproj("MapBoard.UI"));
        }

        [Fact]
        public void PresentationSources_DoNotTouchWpfOrMapRuntime()
        {
            string directory = Path.Combine(FindRepositoryRoot(), "MapBoard.Presentation");
            string[] forbidden =
            [
                "System.Windows",
                "PresentationFramework",
                "MapBoard.UI",
                "MapBoard.Wpf",
                "GeometryEditor",
                "new MapPoint(",
                "MapView",
            ];

            string[] violations = Directory
                .EnumerateFiles(directory, "*.cs", SearchOption.AllDirectories)
                .Where(p => !p.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}"))
                .SelectMany(path => forbidden
                    .Where(token => File.ReadAllText(path).Contains(token, StringComparison.Ordinal))
                    .Select(token => $"{Path.GetFileName(path)} 含 {token}"))
                .ToArray();

            Assert.Empty(violations);
        }

        [Fact]
        public void PresentationAssembly_HasNoWpfReference()
        {
            Assembly assembly = typeof(MapBoard.Presentation.ViewModels.ViewModelBase).Assembly;
            string[] referenceNames = assembly.GetReferencedAssemblies().Select(p => p.Name).ToArray();

            Assert.DoesNotContain("PresentationFramework", referenceNames);
            Assert.DoesNotContain("PresentationCore", referenceNames);
            Assert.DoesNotContain("WindowsBase", referenceNames);
            Assert.DoesNotContain("MapBoard", referenceNames);
            Assert.DoesNotContain("MapBoard.Wpf", referenceNames);
        }
    }
}
