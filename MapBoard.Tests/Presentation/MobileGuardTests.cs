using MapBoard.Tests.TestInfrastructure;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B11 的静态入口守卫：安卓端不再允许出现静态取页面/地图/配置/服务的写法。
    /// </summary>
    /// <remarks>
    /// 用源码文本断言而不是反射：这些类型在 net10.0-android 里，测试宿主引用不到；
    /// 断言的是“代码里不再出现这些调用点”，与编译无关，改坏了会直接失败。
    /// </remarks>
    public class MobileGuardTests
    {
        private static string MauiRoot => Path.Combine(RepositoryPaths.Root, "MapBoard.MAUI");

        private static string PresentationRoot => Path.Combine(RepositoryPaths.Root, "MapBoard.Presentation");

        private static IEnumerable<string> EnumerateSources(string directory)
        {
            return Directory
                .EnumerateFiles(directory, "*.cs", SearchOption.AllDirectories)
                .Where(p => !p.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}")
                    && !p.Contains($"{Path.DirectorySeparatorChar}bin{Path.DirectorySeparatorChar}"));
        }

        [Theory]
        [InlineData("MainPage.Current")]
        [InlineData("MainMapView.Current")]
        [InlineData("MainMapView.Instances")]
        [InlineData("MainMapView.instances")]
        [InlineData("MobileConfig.Instance")]
        [InlineData("TrackService.Current")]
        [InlineData("TrackService.CurrentChanged")]
        [InlineData("MenuService.Instance")]
        [InlineData("NativeBusyIndicator.Instance")]
        [InlineData("ProgressPopup")]
        [InlineData("App.Services")]
        [InlineData("FolderPaths.")]
        [InlineData("SafeArea.Update(")]
        [InlineData("SafeArea.Current")]
        public void MauiSources_MustNotUseStaticEntryPoints(string forbiddenToken)
        {
            // 以点开头的 token（若以后加入本 Theory）本身是片段，用子串匹配；
            // 标识符 token 用负向后行，避免 FolderPaths. 误伤 MobileFolderPaths.（与桌面守卫口径一致）。
            bool substringOnly = forbiddenToken.StartsWith(".", StringComparison.Ordinal);
            var pattern = new System.Text.RegularExpressions.Regex(
                $"(?<![A-Za-z0-9_]){System.Text.RegularExpressions.Regex.Escape(forbiddenToken)}");
            string[] violations = EnumerateSources(MauiRoot)
                .Where(p =>
                {
                    string text = File.ReadAllText(p);
                    return substringOnly
                        ? text.Contains(forbiddenToken, StringComparison.Ordinal)
                        : pattern.IsMatch(text);
                })
                .Select(Path.GetFileName)
                .ToArray();

            Assert.True(violations.Length == 0,
                $"MapBoard.MAUI 里仍有静态入口 {forbiddenToken}：{string.Join("、", violations)}");
        }

        [Theory]
        [InlineData(".DisplayAlert(")]
        [InlineData(".DisplayActionSheet(")]
        [InlineData("DisplayPromptAsync(")]
        public void MauiSources_MustNotCallPageDialogsDirectly(string forbiddenToken)
        {
            // DialogService 就是把 IDialogService 落到平台弹窗的实现，允许它调用页面弹窗
            string[] violations = EnumerateSources(MauiRoot)
                .Where(p => Path.GetFileName(p) != "DialogService.cs")
                .Where(p => File.ReadAllText(p).Contains(forbiddenToken, StringComparison.Ordinal))
                .Select(Path.GetFileName)
                .ToArray();

            Assert.True(violations.Length == 0,
                $"MapBoard.MAUI 里仍有直接调用的页面弹窗 {forbiddenToken}：{string.Join("、", violations)}");
        }

        [Fact]
        public void MauiSources_MustAccessServiceContainerOnlyThroughCompositionRoot()
        {
            // 框架实例化对象（页面/控件/平台回调）只能通过 CompositionRoot 取容器；
            // 各写一份 IPlatformApplication.Current?.Services 会让“未初始化”时的行为不一致。
            string[] violations = EnumerateSources(MauiRoot)
                .Where(p => Path.GetFileName(p) != "CompositionRoot.cs")
                .Where(p => File.ReadAllText(p).Contains("IPlatformApplication.Current", StringComparison.Ordinal))
                .Select(Path.GetFileName)
                .ToArray();

            Assert.True(violations.Length == 0,
                $"MapBoard.MAUI 里仍有绕过 CompositionRoot 取容器的写法：{string.Join("、", violations)}");
        }

        [Fact]
        public void MauiSources_MustNotHaveHandWrittenINotifyPropertyChangedViewModels()
        {
            string viewModelsDirectory = Path.Combine(MauiRoot, "ViewModels");
            if (!Directory.Exists(viewModelsDirectory))
            {
                return;
            }

            string[] remaining = Directory
                .EnumerateFiles(viewModelsDirectory, "*.cs", SearchOption.AllDirectories)
                .Select(Path.GetFileName)
                .ToArray();

            Assert.True(remaining.Length == 0,
                $"MapBoard.MAUI/ViewModels 应已清空，仍剩：{string.Join("、", remaining)}");
        }

        [Fact]
        public void MauiSources_AsyncVoidCountShouldStayLow()
        {
            string[] violations = EnumerateSources(MauiRoot)
                .Where(p => File.ReadAllText(p).Contains("async void", StringComparison.Ordinal))
                .ToArray();

            // 计的是包含 async void 的文件数。事件处理器（返回键、生命周期、点击）必须是 async void，允许保留；
            // 阈值 15 对应 B11 结束时的 14 个文件（起点是 15 个文件/40 个方法），再增加说明业务逻辑又回到视图里了
            Assert.True(violations.Length <= 15,
                $"async void 仍有 {violations.Length} 个文件：{string.Join("、", violations.Select(p => Path.GetFileName(p)))}");
        }

        [Fact]
        public void MauiSources_MustNotUseTheOldSafeAreaStatic()
        {
            string[] violations = EnumerateSources(MauiRoot)
                .Where(p =>
                {
                    string text = File.ReadAllText(p);
                    return text.Contains("SafeArea.Top", StringComparison.Ordinal)
                        || text.Contains("SafeArea.Bottom", StringComparison.Ordinal)
                        || text.Contains("SafeArea.Left", StringComparison.Ordinal)
                        || text.Contains("SafeArea.Right", StringComparison.Ordinal)
                        || text.Contains("SafeArea.Changed", StringComparison.Ordinal);
                })
                .Select(Path.GetFileName)
                .ToArray();

            Assert.True(violations.Length == 0,
                $"MapBoard.MAUI 里仍在用静态安全区：{string.Join("、", violations)}");
        }

        [Fact]
        public void SharedLayer_MustNotReferenceMauiOrTheAndroidProject()
        {
            // 只查真正的引用（using / 工程引用），不查注释里出现的类型名文本：
            // BindingFailureClassifier 会按 “Microsoft.Maui.Controls.*” 这种字面量分类绑定失败，那是数据不是依赖。
            string[] violations = EnumerateSources(PresentationRoot)
                .Where(p =>
                {
                    string text = File.ReadAllText(p);
                    return text.Contains("using Microsoft.Maui", StringComparison.Ordinal)
                        || text.Contains("using MapBoard.MAUI", StringComparison.Ordinal);
                })
                .Select(Path.GetFileName)
                .ToArray();

            Assert.True(violations.Length == 0,
                $"共享层出现了安卓/MAUI 依赖：{string.Join("、", violations)}");
        }

        [Fact]
        public void MauiXaml_WithBindingsMustDeclareDataType()
        {
            string[] violations = Directory
                .EnumerateFiles(MauiRoot, "*.xaml", SearchOption.AllDirectories)
                .Where(p => !p.Contains($"{Path.DirectorySeparatorChar}obj{Path.DirectorySeparatorChar}"))
                .Where(p =>
                {
                    string text = File.ReadAllText(p);
                    if (!text.Contains("{Binding", StringComparison.Ordinal))
                    {
                        return false;
                    }
                    // MapPage 只有元素绑定（Source={x:Reference}），没有 ViewModel
                    if (Path.GetFileName(p) == "MapPage.xaml")
                    {
                        return false;
                    }
                    return !text.Contains("x:DataType", StringComparison.Ordinal);
                })
                .Select(Path.GetFileName)
                .ToArray();

            Assert.True(violations.Length == 0,
                $"有绑定但没有 x:DataType 的 XAML：{string.Join("、", violations)}");
        }

        [Fact]
        public void DeadViewBox_ShouldBeRemoved()
        {
            Assert.False(File.Exists(Path.Combine(MauiRoot, "Views", "ViewBox.cs")),
                "ViewBox.cs 全仓无引用，应在 B11 删除");
        }
    }
}
