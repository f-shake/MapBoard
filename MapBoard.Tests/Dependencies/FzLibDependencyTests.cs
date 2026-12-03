using MapBoard.IO;
using MapBoard.Model;
using System;
using System.IO;
using System.Linq;
using System.Reflection;
using MapBoard.Tests.TestInfrastructure;
using Xunit;

namespace MapBoard.Tests.Dependencies
{
    /// <summary>
    /// B4 的客观闸门：我们的程序集不得再直接引用闭源的 FzStandardLib，同时必须真的用上了 NuGet 的 FzLib。
    /// 编译器只为“实际用到的类型”写 AssemblyRef，所以这个断言等价于“代码里没有残留的旧库 API 调用”。
    /// 注意：`libs/` 的 5 个闭源 DLL 已在 B5 整目录删除；FzStandardLib 从 B4 起就不再被我们的程序集引用。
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
            string[] references = GetReferenceNames(typeof(IFolderPaths).Assembly);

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
            Assert.Contains(PackageAssemblyName, GetReferenceNames(typeof(IFolderPaths).Assembly));
            // Model 只在源码里少量用到 FzLib（如 ForEach），B7 把最后一处 List.ForEach 改成普通循环后，
            // 编译器不再把这个引用写进程序集元数据。这里改成查工程文件——要守的是“依赖声明还在”，
            // 不是“编译产物里恰好用到了”。
            string modelCsproj = File.ReadAllText(
                Path.Combine(RepositoryPaths.Root, "MapBoard.Model", "MapBoard.Model.csproj"));
            Assert.Contains("FzLib", modelCsproj);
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
