using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="ImportViewModel"/> 的契约测试：地图包目录枚举（缺失/过滤/倒序/50 条上限）、
    /// 导入参数守卫与失败提示。成功导入需要真实地图包，不在单测范围内。
    /// </summary>
    public class MobileImportViewModelTests
    {
        private sealed class Context : IDisposable
        {
            public FakeMobileStoragePaths Paths { get; } = new FakeMobileStoragePaths();

            public NoopDialogService Dialogs { get; } = new NoopDialogService();

            public FakeLoadingService Loading { get; } = new FakeLoadingService();

            public FakeMobileShell Shell { get; } = new FakeMobileShell();

            public ImportViewModel Create()
            {
                return new ImportViewModel(Paths, Dialogs, Loading, Shell);
            }

            public string WritePackage(string fileName, string content = "package")
            {
                Directory.CreateDirectory(Paths.PackagePath);
                string path = Path.Combine(Paths.PackagePath, fileName);
                File.WriteAllText(path, content);
                return path;
            }

            public void Dispose()
            {
                Paths.Dispose();
            }
        }

        [Fact]
        public void Constructor_NullArguments_Throw()
        {
            FakeMobileStoragePaths paths = new FakeMobileStoragePaths();
            NoopDialogService dialogs = new NoopDialogService();
            FakeLoadingService loading = new FakeLoadingService();
            FakeMobileShell shell = new FakeMobileShell();
            try
            {
                Assert.Throws<ArgumentNullException>(() => new ImportViewModel(null, dialogs, loading, shell));
                Assert.Throws<ArgumentNullException>(() => new ImportViewModel(paths, null, loading, shell));
                Assert.Throws<ArgumentNullException>(() => new ImportViewModel(paths, dialogs, null, shell));
                Assert.Throws<ArgumentNullException>(() => new ImportViewModel(paths, dialogs, loading, null));
            }
            finally
            {
                paths.Dispose();
            }
        }

        [Fact]
        public async Task LoadFilesAsync_MissingDirectory_LeavesEmptyList()
        {
            using Context context = new();
            ImportViewModel viewModel = context.Create();

            await viewModel.LoadFilesAsync();

            Assert.Empty(viewModel.Files);
        }

        [Fact]
        public async Task LoadFilesAsync_OnlyListsMbmpkgFilesNewestFirstByPath()
        {
            using Context context = new();
            context.WritePackage("a.mbmpkg");
            context.WritePackage("b.mbmpkg");
            context.WritePackage("ignore.txt");
            ImportViewModel viewModel = context.Create();

            await viewModel.LoadFilesAsync();

            Assert.Equal(new[] { "b", "a" }, viewModel.Files.Select(p => p.Name).ToArray());
        }

        [Fact]
        public async Task LoadFilesAsync_MoreThanFifty_KeepsFiftyNewestByPath()
        {
            using Context context = new();
            for (int i = 0; i < 55; i++)
            {
                context.WritePackage($"pkg_{i:00}.mbmpkg");
            }
            ImportViewModel viewModel = context.Create();

            await viewModel.LoadFilesAsync();

            Assert.Equal(50, viewModel.Files.Count);
            Assert.Equal("pkg_54", viewModel.Files[0].Name);
            Assert.DoesNotContain(viewModel.Files, p => p.Name == "pkg_04");
        }

        [Fact]
        public async Task ImportAsync_EmptyPathOrNullLayers_DoesNothing()
        {
            using Context context = new();
            ImportViewModel viewModel = context.Create();
            TestLayerCollection layers = new TestLayerCollection();

            await viewModel.ImportAsync("", layers);
            await viewModel.ImportAsync(null, layers);
            await viewModel.ImportAsync(Path.Combine(context.Paths.PackagePath, "x.mbmpkg"), null);

            Assert.Equal(0, context.Loading.BeginCount);
            Assert.Empty(context.Dialogs.Errors);
            Assert.Equal(0, context.Shell.CloseCount);
        }

        [Fact]
        public async Task ImportAsync_MissingPackage_ShowsErrorAndKeepsPanelOpen()
        {
            using Context context = new();
            ImportViewModel viewModel = context.Create();

            await viewModel.ImportAsync(Path.Combine(context.Paths.PackagePath, "missing.mbmpkg"), new TestLayerCollection());

            Assert.Contains("加载失败", context.Dialogs.Errors);
            Assert.Equal(0, context.Shell.CloseCount);
            Assert.Equal(1, context.Loading.DisposeCount);
        }

        [Fact]
        public async Task ImportAsync_InvalidPackageFile_ShowsErrorAndKeepsPanelOpen()
        {
            using Context context = new();
            string path = context.WritePackage("broken.mbmpkg", "这不是 zip 包");
            ImportViewModel viewModel = context.Create();

            await viewModel.ImportAsync(path, new TestLayerCollection());

            Assert.Contains("加载失败", context.Dialogs.Errors);
            Assert.Equal(0, context.Shell.CloseCount);
        }

        [Fact]
        public void Files_InitialValueIsEmptyCollection()
        {
            using Context context = new();

            ImportViewModel viewModel = context.Create();

            Assert.NotNull(viewModel.Files);
            Assert.Empty(viewModel.Files);
        }
    }
}
