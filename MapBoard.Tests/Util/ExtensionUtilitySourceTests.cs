using System.IO;
using MapBoard.Tests.TestInfrastructure;
using Xunit;

namespace MapBoard.Tests.Util
{
    /// <summary>
    /// L8 的源码守卫。ExtensionService 在 <c>MapBoard.UI</c> 里（测试工程不引用它），
    /// 所以这里断言的是“实现形状”；真正的加载/重试/HTTP 行为需要构建后手测。
    /// </summary>
    public class ExtensionUtilitySourceTests
    {
        [Fact]
        public void AllEnginesList_IsInitialized()
        {
            string source = ReadSource();

            // 程序目录里一个扩展 DLL 都没有时，All 也不能空引用（L8①）
            Assert.Matches(
                @"private\s+readonly\s+List<IExtensionEngine>\s+all\s*=\s*new\s+List<IExtensionEngine>\s*\(\s*\)",
                source);
        }

        [Fact]
        public void HttpGetAsync_NoPerRequestClientNorAccumulatingHeaders()
        {
            string source = ReadSource();

            // L8③：客户端保持进程级共享；User-Agent 走每次请求的请求头，不写共享客户端的默认请求头
            Assert.DoesNotContain("new HttpClient()", source);
            Assert.DoesNotContain("DefaultRequestHeaders", source);
            Assert.Matches(@"private\s+static\s+readonly\s+HttpClient\s+\w+\s*=", source);
            Assert.DoesNotContain("client.GetAsync(", source);
        }

        [Fact]
        public void FailedDlls_AreNotMarkedLoaded_SoTheyCanBeRetried()
        {
            string source = ReadSource();

            // L8②：按 DLL 全路径记账；失败的不进 loadedDlls、进 failedDlls，下次调用会重试
            Assert.Contains("HashSet<string> loadedDlls", source);
            Assert.Contains("HashSet<string> failedDlls", source);
            Assert.Contains("Path.GetFullPath(dll)", source);
            Assert.Contains("loadedDlls.Contains(fullPath)", source);
            Assert.Contains("loadedDlls.Add(fullPath)", source);
            Assert.Contains("failedDlls.Add(fullPath)", source);
            // 「能不能搜索」与「要不要重试」必须是两件事：isLoaded 跑完一轮就是 true，
            // 否则一个坏扩展会让搜索功能在本进程里永久不可用
            Assert.Contains("isLoaded = true;", source);
            // L8④：并发调用由实例锁串行化
            Assert.Contains("lock (loadLock)", source);
        }

        [Fact]
        public void ExtensionService_TakesSettingsByInjection_NotStaticInstance()
        {
            string source = ReadSource();

            // B11.1：静态设置访问点必须清零，设置走构造注入
            Assert.DoesNotContain("Config.Instance", source);
            Assert.Contains("ExtensionService(ISettingsService settings)", source);
        }

        private static string ReadSource()
        {
            return File.ReadAllText(RepositoryPaths.Combine("MapBoard.UI", "Util", "ExtensionService.cs"));
        }
    }
}
