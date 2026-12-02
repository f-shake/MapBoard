using System.IO;
using MapBoard.Tests.TestInfrastructure;
using Xunit;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// D29 的源码守卫。像素行为由 <see cref="MapBoard.Tests.Wpf.BitmapSourceHelperTests"/> 直接覆盖；
    /// 这里守的是“泄漏点不会再长回来”：既不能重新申请非托管内存，也不能把像素逻辑塞回
    /// <c>GeoViewHelper</c>（那样测试工程就调不到了）。
    /// </summary>
    public class GeoViewHelperLeakGuardTests
    {
        [Fact]
        public void GeoViewHelper_DoesNotUseUnmanagedAllocation()
        {
            string source = ReadSource();

            // 泄漏点就是那块从不释放的 HGlobal 内存（D29），连申请都不应该再出现
            Assert.DoesNotContain("AllocHGlobal(", source);
            Assert.DoesNotContain("FreeHGlobal(", source);
        }

        [Fact]
        public void GeoViewHelper_DelegatesPixelConversionToWpfHelper()
        {
            string source = ReadSource();

            // 像素转换必须走 MapBoard.Wpf 的公共帮助类：测试工程引用了 MapBoard.Wpf，能直接测它
            Assert.Contains("BitmapSourceHelper.ToBitmap(", source);
        }

        [Fact]
        public void WpfHelper_DoesNotUseUnmanagedAllocation()
        {
            string source = File.ReadAllText(
                RepositoryPaths.Combine("MapBoard.Wpf", "Imaging", "BitmapSourceHelper.cs"));

            Assert.DoesNotContain("AllocHGlobal(", source);
            Assert.DoesNotContain("FreeHGlobal(", source);
        }

        private static string ReadSource()
        {
            return File.ReadAllText(RepositoryPaths.Combine("MapBoard.UI", "Mapping", "GeoViewHelper.cs"));
        }
    }
}
