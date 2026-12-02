using System;
using System.IO;
using System.Linq;
using System.Reflection;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// B6 去 Fody 的守卫：工程配置与产物里都不能再出现 Fody / PropertyChanged。
    /// </summary>
    public class MvvmFodyRemovalTests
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

        [Theory]
        [InlineData("MapBoard.Model")]
        [InlineData("MapBoard.Core")]
        public void Project_HasNoFodyPackageNorWeaverFile(string project)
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
        public void UiProject_StillKeepsFody_UntilB9()
        {
            // B6 只做 Core/Model；UI 的织入面留给 B9 收口。这条用例守的是“别顺手提前删了”。
            string root = FindRepositoryRoot();
            Assert.True(File.Exists(Path.Combine(root, "MapBoard.UI", "FodyWeavers.xml")),
                "MapBoard.UI 的 FodyWeavers.xml 应保留到 B9");
        }

        [Fact]
        public void ModelAndCoreAssemblies_DoNotReferenceFody()
        {
            foreach (Type probe in new[] { typeof(MapBoard.Model.LayerInfo), typeof(Parameters) })
            {
                string[] referenceNames = probe.Assembly.GetReferencedAssemblies().Select(p => p.Name).ToArray();
                Assert.DoesNotContain("Fody", referenceNames);
                Assert.DoesNotContain("PropertyChanged", referenceNames);
            }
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

