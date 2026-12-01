using MapBoard.IO;
using MapBoard.Model;
using System;
using System.Linq;
using System.Reflection;
using Xunit;

namespace MapBoard.Tests.Dependencies
{
    /// <summary>
    /// B4 的客观闸门：我们的程序集不得再直接引用闭源的 FzStandardLib，同时必须真的用上了 NuGet 的 FzLib。
    /// 编译器只为“实际用到的类型”写 AssemblyRef，所以这个断言等价于“代码里没有残留的旧库 API 调用”。
    /// 注意：FzStandardLib.dll 仍是 FzCoreLib.Windows / ModernWpf.FzExtension 的运行时依赖（B5 才删），
    /// 本批只要求我们的程序集不引用它。
    /// </summary>
    public class FzLibDependencyTests
    {
        private const string LegacyAssemblyName = "FzStandardLib";
        private const string PackageAssemblyName = "FzLib";

        private static string[] GetReferenceNames(Assembly assembly)
        {
            return assembly.GetReferencedAssemblies()
                .Select(p => p.Name)
                .Where(p => p != null)
                .ToArray();
        }

        [Fact]
        public void CoreAssembly_DoesNotReferenceLegacyFzStandardLib()
        {
            string[] references = GetReferenceNames(typeof(FolderPaths).Assembly);

            Assert.DoesNotContain(LegacyAssemblyName, references);
        }

        [Fact]
        public void ModelAssembly_DoesNotReferenceLegacyFzStandardLib()
        {
            string[] references = GetReferenceNames(typeof(LayerInfo).Assembly);

            Assert.DoesNotContain(LegacyAssemblyName, references);
        }

        [Fact]
        public void TestsAssembly_DoesNotReferenceLegacyFzStandardLib()
        {
            string[] references = GetReferenceNames(typeof(FzLibDependencyTests).Assembly);

            Assert.DoesNotContain(LegacyAssemblyName, references);
        }

        [Fact]
        public void CoreAndModel_ReferenceTheFzLibPackage()
        {
            Assert.Contains(PackageAssemblyName, GetReferenceNames(typeof(FolderPaths).Assembly));
            Assert.Contains(PackageAssemblyName, GetReferenceNames(typeof(LayerInfo).Assembly));
        }

        // 版本闸门：与 Directory.Packages.props 里的 FzLib 版本保持同步；升级 NuGet 包时这条要一起改
        [Fact]
        public void FzLibPackage_IsVersion3_3_6()
        {
            Assembly assembly = typeof(FzLib.Programming.NotifyPropertyChangedExtensions).Assembly;

            Assert.Equal(PackageAssemblyName, assembly.GetName().Name);
            Assert.Equal(new Version(3, 3, 6, 0), assembly.GetName().Version);
        }
    }
}
