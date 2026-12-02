using System;
using System.IO;
using System.Linq;
using System.Reflection;
using MapBoard.Tests.TestInfrastructure;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// 去 Fody 的守卫：B6 收掉 Core/Model，B9 收掉桌面端，全仓不再有织入。
    /// </summary>
    public class MvvmFodyRemovalTests
    {
        private static string FindRepositoryRoot()
        {
            return RepositoryPaths.Root;
        }

        [Theory]
        [InlineData("MapBoard.Model")]
        [InlineData("MapBoard.Core")]
        [InlineData("MapBoard.Presentation")]
        public void SharedProjects_HaveNoFodyPackageNorWeaverFile(string project)
        {
            string root = FindRepositoryRoot();
            string csproj = File.ReadAllText(Path.Combine(root, project, project + ".csproj"));

            Assert.DoesNotContain("PropertyChanged.Fody", csproj);
            Assert.DoesNotContain("<PackageReference Include=\"Fody\"", csproj);
            Assert.False(File.Exists(Path.Combine(root, project, "FodyWeavers.xml")),
                $"{project} 目录下不应该再有 FodyWeavers.xml");
            // 换成 CommunityToolkit.Mvvm 之后才能算是“去 Fody 且仍有通知能力”
            Assert.Contains("CommunityToolkit.Mvvm", csproj);
        }

        [Fact]
        public void UiProject_HasNoFodyPackageNorWeaverFile()
        {
            // B6 时这条守的是“别提前删”；B9 把桌面端的织入面收干净之后，它反过来守“别再加回来”
            string root = FindRepositoryRoot();
            string project = "MapBoard.UI";
            string csproj = File.ReadAllText(Path.Combine(root, project, project + ".csproj"));

            Assert.DoesNotContain("PropertyChanged.Fody", csproj);
            Assert.DoesNotContain("<PackageReference Include=\"Fody\"", csproj);
            Assert.False(File.Exists(Path.Combine(root, project, "FodyWeavers.xml")),
                $"{project} 目录下不应该再有 FodyWeavers.xml");
            Assert.False(File.Exists(Path.Combine(root, project, "FodyWeavers.xsd")),
                $"{project} 目录下不应该再有遗留的 FodyWeavers.xsd");
        }

        [Fact]
        public void Repository_HasNoFodyWeaverFilesAtAll()
        {
            string[] leftovers = Directory
                .EnumerateFiles(FindRepositoryRoot(), "FodyWeavers.*", SearchOption.AllDirectories)
                .Where(p => !p.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}"))
                .Where(p => !p.Contains($"{Path.DirectorySeparatorChar}bin{Path.DirectorySeparatorChar}"))
                .Where(p => !p.Contains($"{Path.DirectorySeparatorChar}Generation{Path.DirectorySeparatorChar}"))
                .ToArray();

            Assert.Empty(leftovers);
        }

        [Fact]
        public void CentralPackageFile_DoesNotMentionFody()
        {
            string props = File.ReadAllText(Path.Combine(FindRepositoryRoot(), "Directory.Packages.props"));

            Assert.DoesNotContain("Fody", props);
        }

        [Fact]
        public void SharedAssemblies_DoNotReferenceFody()
        {
            foreach (Type probe in new[]
            {
                typeof(MapBoard.Model.LayerInfo),
                typeof(Parameters),
                typeof(MapBoard.Presentation.ViewModels.ViewModelBase),
            })
            {
                string[] referenceNames = probe.Assembly.GetReferencedAssemblies().Select(p => p.Name).ToArray();
                Assert.DoesNotContain("Fody", referenceNames);
                Assert.DoesNotContain("PropertyChanged", referenceNames);
            }
        }

        [Fact]
        public void BuildOutput_HasNoPropertyChangedAssembly()
        {
            // B5/B6 之前 PropertyChanged.dll 会随桌面端输出（PropertyChanged.Fody 没设 PrivateAssets）；
            // 去掉织入器之后它不该再被复制到任何输出目录
            string generation = Path.Combine(FindRepositoryRoot(), "Generation");
            if (!Directory.Exists(generation))
            {
                return; // 没构建过就没有产物可查
            }
            string[] found = Directory
                .EnumerateFiles(generation, "PropertyChanged.dll", SearchOption.AllDirectories)
                .ToArray();

            Assert.True(found.Length == 0,
                "输出目录里不应再有 PropertyChanged.dll。若是升级前的陈旧产物，删掉 Generation/<配置> 再重新构建：" +
                string.Join("；", found));
        }

        [Fact]
        public void ModelTypes_StillRaisePropertyChanged_AfterMigration()
        {
            // 去掉织入器不等于去掉通知：属性变化仍然要发事件
            var layer = new MapBoard.Model.LayerInfo() { Name = "图层" };
            string changed = null;
            layer.PropertyChanged += (sender, e) => changed = e.PropertyName;

            layer.Name = "改名";

            Assert.Equal(nameof(MapBoard.Model.LayerInfo.Name), changed);
        }
    }
}
