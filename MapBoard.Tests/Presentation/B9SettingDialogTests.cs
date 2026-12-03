using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.Presentation.ViewModels.Panels;
using System;
using System.Collections.Generic;
using System.IO;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B9 设置页 ViewModel 的契约：主题映射、备份计数、缓存导入进度、重启与关闭保存。
    /// </summary>
    public class B9SettingDialogTests
    {
        private static SettingDialogViewModel CreateViewModel(
            FakeSettingsService settings,
            FakeNavigator navigator = null,
            FakeTileCacheService tileCache = null,
            string backupPath = null)
        {
            return new SettingDialogViewModel(
                new FakeBaseLayerService(),
                tileCache ?? new FakeTileCacheService(),
                navigator ?? new FakeNavigator(),
                new NoopDialogService(),
                new FakeLogger(),
                backupPath: backupPath ?? Path.GetTempPath())
            {
                Settings = settings,
            };
        }

        private static string CreateTempDirectory()
        {
            string path = Path.Combine(Path.GetTempPath(), "MapBoard.B9Tests", Guid.NewGuid().ToString("N"));
            Directory.CreateDirectory(path);
            return path;
        }

        [Fact]
        public void Theme_MapsBetweenComboBoxIndexAndSettingsTheme()
        {
            FakeSettingsService settings = new FakeSettingsService { Theme = -1 };
            SettingDialogViewModel vm = CreateViewModel(settings);

            // 旧配置里暗色写的是 -1，读出来要映射成下拉框第 2 项（D77 的兼容分支）
            Assert.Equal(2, vm.Theme);

            settings.Theme = 2;
            Assert.Equal(2, vm.Theme);

            vm.Theme = 0;
            Assert.Equal(0, settings.Theme);

            vm.Theme = 1;
            Assert.Equal(1, settings.Theme);

            // 写的时候必须是 2：消费方只认 0/1/2，写 -1 会让「暗色」在亮色系统上完全不生效（D77）
            vm.Theme = 2;
            Assert.Equal(2, settings.Theme);
        }

        [Fact]
        public void Theme_ReadsBackSettingsChanges()
        {
            FakeSettingsService settings = new FakeSettingsService();
            SettingDialogViewModel vm = CreateViewModel(settings);

            settings.Theme = -1;
            Assert.Equal(2, vm.Theme);

            settings.Theme = 1;
            Assert.Equal(1, vm.Theme);
        }

        [Fact]
        public void CurrentBackupCount_CountsMbmpkgFilesInBackupDirectory()
        {
            string directory = CreateTempDirectory();
            try
            {
                File.WriteAllText(Path.Combine(directory, "a.mbmpkg"), "");
                File.WriteAllText(Path.Combine(directory, "b.mbmpkg"), "");
                File.WriteAllText(Path.Combine(directory, "c.txt"), "");
                SettingDialogViewModel vm = CreateViewModel(new FakeSettingsService(), backupPath: directory);

                Assert.Equal(2, vm.CurrentBackupCount);
            }
            finally
            {
                Directory.Delete(directory, true);
            }
        }

        [Fact]
        public async Task ImportCachesAsync_ProgressStartsAtZeroAndEndsAtOne()
        {
            string directory = CreateTempDirectory();
            try
            {
                string databasePath = Path.Combine(directory, "imported.db");
                File.WriteAllBytes(databasePath, Array.Empty<byte>());
                FakeTileCacheService tileCache = new FakeTileCacheService();
                SettingDialogViewModel vm = CreateViewModel(new FakeSettingsService(), tileCache: tileCache, backupPath: directory);

                Assert.Equal(0d, vm.CacheImportProgress);

                await vm.ImportCachesAsync(databasePath);

                Assert.Equal(1d, vm.CacheImportProgress);
                Assert.Equal(databasePath, tileCache.LastImportPath);
                // 导入结束后窗口恢复可用（忙碌状态只在操作期间生效）
                Assert.True(vm.IsEnabled);
            }
            finally
            {
                Directory.Delete(directory, true);
            }
        }

        [Fact]
        public async Task RestartAsync_CallsNavigatorExactlyOnce()
        {
            FakeNavigator navigator = new FakeNavigator();
            SettingDialogViewModel vm = CreateViewModel(new FakeSettingsService(), navigator: navigator);

            await vm.RestartAsync();

            Assert.Equal(1, navigator.RestartCount);
        }

        [Fact]
        public void OnWindowClosing_SavesSettingsOnce()
        {
            FakeSettingsService settings = new FakeSettingsService();
            SettingDialogViewModel vm = CreateViewModel(settings);

            Assert.True(vm.OnWindowClosing());
            Assert.Equal(1, settings.SaveCount);
        }

        [Fact]
        public void OnWindowClosing_WhenBusy_CancelsAndDoesNotSave()
        {
            FakeSettingsService settings = new FakeSettingsService();
            SettingDialogViewModel vm = CreateViewModel(settings);

            vm.BeginBackup();
            Assert.False(vm.OnWindowClosing());
            Assert.Equal(0, settings.SaveCount);

            vm.EndBackup();
            Assert.True(vm.OnWindowClosing());
            Assert.Equal(1, settings.SaveCount);
        }

        [Fact]
        public void FormatGpxAssociated_Changed_RaisesNotification()
        {
            FakeSettingsService settings = new FakeSettingsService();
            SettingDialogViewModel vm = CreateViewModel(settings);
            bool? reported = null;
            vm.GpxAssociationChanged += (sender, associated) => reported = associated;

            vm.FormatGpxAssociated = true;

            Assert.True(vm.FormatGpxAssociated);
            Assert.True(reported == true);
        }

        [Fact]
        public void FormatMbmpkgAssociated_InitialValue_DoesNotRaiseNotification()
        {
            int raised = 0;
            SettingDialogViewModel vm = new SettingDialogViewModel(
                new FakeBaseLayerService(),
                new FakeTileCacheService(),
                new FakeNavigator(),
                new NoopDialogService(),
                new FakeLogger(),
                backupPath: Path.GetTempPath(),
                formatMbmpkgAssociated: true)
            {
                Settings = new FakeSettingsService(),
            };
            vm.MbmpkgAssociationChanged += (sender, associated) => raised++;

            Assert.True(vm.FormatMbmpkgAssociated);
            Assert.Equal(0, raised);
        }

        [Fact]
        public void AddBaseLayer_TargetsAttachedPanelViewModel()
        {
            FakeSettingsService settings = new FakeSettingsService();
            SettingDialogViewModel vm = CreateViewModel(settings);
            BaseLayersPanelViewModel panel = new BaseLayersPanelViewModel(new FakeBaseLayerService())
            {
                Settings = settings,
            };
            vm.AttachBaseLayers(panel);
            BaseLayerInfo layer = new BaseLayerInfo(BaseLayerType.WebTiledLayer, "https://example.com/{z}/{x}/{y}");

            vm.AddBaseLayer(layer);

            Assert.Same(panel, vm.BaseLayers);
            Assert.Contains(layer, panel.BaseLayers);

            vm.ApplyBaseLayers();
            Assert.Contains(layer, settings.BaseLayers);
        }

        [Fact]
        public void RemoveSelectedBaseLayers_RemovesSelectionFromAttachedPanel()
        {
            FakeSettingsService settings = new FakeSettingsService
            {
                BaseLayers = new List<BaseLayerInfo>
                {
                    new BaseLayerInfo(BaseLayerType.WebTiledLayer, "https://example.com/{z}/{x}/{y}"),
                },
            };
            SettingDialogViewModel vm = CreateViewModel(settings);
            BaseLayersPanelViewModel panel = new BaseLayersPanelViewModel(new FakeBaseLayerService())
            {
                Settings = settings,
            };
            vm.AttachBaseLayers(panel);
            panel.SelectedItem = panel.BaseLayers[0];

            vm.RemoveSelectedBaseLayers();

            Assert.Empty(panel.BaseLayers);
        }
    }

    /// <summary>
    /// 导航服务的假实现：只记调用次数。
    /// </summary>
    public sealed class FakeNavigator : INavigator
    {
        public int RestartCount { get; private set; }

        public int ExitCount { get; private set; }

        public Task RestartMainWindowAsync()
        {
            RestartCount++;
            return Task.CompletedTask;
        }

        public Task ExitAsync()
        {
            ExitCount++;
            return Task.CompletedTask;
        }
    }

    /// <summary>
    /// 瓦片缓存服务的假实现：记录路径、同步上报一次进度。
    /// </summary>
    public sealed class FakeTileCacheService : ITileCacheService
    {
        public string LastImportPath { get; private set; }

        public int ClearCount { get; private set; }

        public Exception ImportException { get; set; }

        public Task ClearAsync()
        {
            ClearCount++;
            return Task.CompletedTask;
        }

        public Task MergeImportAsync(string path, IProgress<double> progress)
        {
            LastImportPath = path;
            progress?.Report(0.5);
            if (ImportException != null)
            {
                throw ImportException;
            }
            return Task.CompletedTask;
        }
    }
}
