using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Caption;
using MapBoard.Tests.TestInfrastructure;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.IO;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B9 工作包 H：主窗口 ViewModel 的契约。
    /// </summary>
    /// <remarks>
    /// 覆盖四块：就绪状态与绘制按钮形态的驱动、切换图层后的重算、清除要素历史，
    /// 以及关闭/导入/导出这些带分支与提示的编排。
    /// </remarks>
    public class B9MainWindowTests
    {
        /// <summary>
        /// 主窗口 ViewModel 只要求目录集合非空；用类级共享的临时目录，
        /// 避免每个用例各造一个假实现、在 %TEMP% 下留下永不清理的目录（B11.1 复核发现）。
        /// </summary>
        private static readonly TestFolderPaths SharedFolderPaths = CreateSharedFolderPaths();

        private static TestFolderPaths CreateSharedFolderPaths()
        {
            string root = Path.Combine(Path.GetTempPath(), "MapBoardTests", "b9-mainwindow");
            if (Directory.Exists(root))
            {
                Directory.Delete(root, true);
            }
            return new TestFolderPaths(root);
        }

        [Fact]
        public void IsReady_InitialValue_ComesFromInteractionTask()
        {
            var interaction = new FakeMapInteractionService { CurrentTask = BoardTask.Ready };
            using TestableMainWindowViewModel ready = CreateViewModel(interaction: interaction);
            Assert.True(ready.IsReady);

            interaction.CurrentTask = BoardTask.NotReady;
            using TestableMainWindowViewModel notReady = CreateViewModel(interaction: interaction);
            Assert.False(notReady.IsReady);
        }

        [Fact]
        public void IsReady_FollowsExternalStateAndRaisesPropertyChanged()
        {
            var interaction = new FakeMapInteractionService { CurrentTask = BoardTask.Ready };
            using TestableMainWindowViewModel vm = CreateViewModel(interaction: interaction);
            var changed = new List<string>();
            vm.PropertyChanged += (_, e) => changed.Add(e.PropertyName);

            interaction.CurrentTask = BoardTask.Draw;
            interaction.RaiseStateChanged(CreateStateChanged(interaction.CurrentTask));

            Assert.False(vm.IsReady);
            Assert.Contains(nameof(MainWindowViewModel.IsReady), changed);

            changed.Clear();
            interaction.CurrentTask = BoardTask.Ready;
            interaction.RaiseStateChanged(CreateStateChanged(interaction.CurrentTask));

            Assert.True(vm.IsReady);
            Assert.Contains(nameof(MainWindowViewModel.IsReady), changed);
        }

        [Fact]
        public void VisibleDrawKind_EditablePointLayer_ShowsPointButtonOnly()
        {
            var layers = new TestLayerCollection();
            var layer = new FakeLayer("点图层", GeometryType.Point, canEdit: true);
            layers.SetLayersForTest(layer);
            layers.Selected = layer;

            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers);

            Assert.Equal(GeometryType.Point, vm.VisibleDrawKind);
            Assert.True(vm.ShowPointDrawButton);
            Assert.False(vm.ShowMultiPointDrawButton);
            Assert.False(vm.ShowPolylineDrawButton);
            Assert.False(vm.ShowPolygonDrawButton);
            Assert.False(vm.ShowGenericDrawButton);
        }

        [Fact]
        public void VisibleDrawKind_NonEditableLayer_FallsBackToGenericDrawButton()
        {
            var layers = new TestLayerCollection();
            var layer = new FakeLayer("不可编辑图层", GeometryType.Polygon, canEdit: false);
            layers.SetLayersForTest(layer);
            layers.Selected = layer;

            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers);

            Assert.Null(vm.VisibleDrawKind);
            Assert.True(vm.ShowGenericDrawButton);
            Assert.False(vm.ShowPolygonDrawButton);
        }

        [Fact]
        public void VisibleDrawKind_NoSelectedLayer_FallsBackToGenericDrawButton()
        {
            var layers = new TestLayerCollection();

            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers);

            Assert.Null(vm.VisibleDrawKind);
            Assert.True(vm.ShowGenericDrawButton);
            Assert.False(vm.ShowPointDrawButton);
        }

        [Fact]
        public void DrawButtons_RecomputedWhenSelectedLayerChanges()
        {
            var layers = new TestLayerCollection();
            var pointLayer = new FakeLayer("点图层", GeometryType.Point, canEdit: true);
            var polygonLayer = new FakeLayer("面图层", GeometryType.Polygon, canEdit: true);
            layers.SetLayersForTest(pointLayer, polygonLayer);
            layers.Selected = pointLayer;
            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers);
            Assert.True(vm.ShowPointDrawButton);

            // 选中项变化会经图层集合的 PropertyChanged 通知到 ViewModel，无需视图手动刷新
            layers.Selected = polygonLayer;

            Assert.Equal(GeometryType.Polygon, vm.VisibleDrawKind);
            Assert.True(vm.ShowPolygonDrawButton);
            Assert.False(vm.ShowPointDrawButton);

            layers.Selected = null;

            Assert.True(vm.ShowGenericDrawButton);
        }

        [Fact]
        public void DrawButtons_RecomputedWhenSelectedLayerGeometryTypeChanges()
        {
            var layers = new TestLayerCollection();
            var layer = new FakeLayer("图层", GeometryType.Point, canEdit: true);
            layers.SetLayersForTest(layer);
            layers.Selected = layer;
            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers);
            Assert.True(vm.ShowPointDrawButton);

            layer.GeometryType = GeometryType.Polyline;
            layer.RaiseGeometryTypeChanged();

            Assert.True(vm.ShowPolylineDrawButton);
            Assert.False(vm.ShowPointDrawButton);
        }

        [Fact]
        public void ClearHistories_ClearsEveryLayerHistory()
        {
            var layers = new TestLayerCollection();
            var first = new FakeLayer("图层A", GeometryType.Point, canEdit: true);
            var second = new FakeLayer("图层B", GeometryType.Polyline, canEdit: true);
            first.Histories.Add(CreateHistoryEvent());
            first.Histories.Add(CreateHistoryEvent());
            second.Histories.Add(CreateHistoryEvent());
            layers.SetLayersForTest(first, second);
            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers);

            vm.ClearHistories();

            Assert.Empty(first.Histories);
            Assert.Empty(second.Histories);
        }

        [Fact]
        public async Task CanCloseAsync_WhenNotInitialized_DoesNotSaveLayerConfiguration()
        {
            var settings = new FakeSettingsService { BackupWhenExit = false };
            using TestableMainWindowViewModel vm = CreateViewModel(settings: settings);
            vm.IsProgramInitialized = false;

            bool canClose = await vm.CanCloseAsync();

            Assert.True(canClose);
            // 设置一定要落盘；图层配置在地图没初始化完成时不能写（原实现的 programInitialized 判断）
            Assert.Equal(1, settings.SaveCount);
            Assert.Equal(0, vm.SaveLayerConfigurationCount);
            Assert.Equal(0, vm.BackupCount);
        }

        [Fact]
        public async Task CanCloseAsync_WhenInitialized_SavesLayerConfigurationOnce()
        {
            using TestableMainWindowViewModel vm = CreateViewModel();
            vm.IsProgramInitialized = true;

            bool canClose = await vm.CanCloseAsync();

            Assert.True(canClose);
            Assert.Equal(1, vm.SaveLayerConfigurationCount);
        }

        [Fact]
        public async Task CanCloseAsync_BackupWhenExitEnabled_BacksUpOnce()
        {
            var settings = new FakeSettingsService { BackupWhenExit = true, MaxBackupCount = 7 };
            using TestableMainWindowViewModel vm = CreateViewModel(settings: settings);
            vm.IsProgramInitialized = true;

            await vm.CanCloseAsync();

            Assert.Equal(1, vm.BackupCount);
            Assert.Equal(7, vm.LastBackupMaxCount);
        }

        [Fact]
        public async Task CanCloseAsync_SecondCallWhileBackupRunning_ReturnsFalseAndDoesNotBackupAgain()
        {
            var settings = new FakeSettingsService { BackupWhenExit = true, MaxBackupCount = 7 };
            using TestableMainWindowViewModel vm = CreateViewModel(settings: settings);
            vm.IsProgramInitialized = true;
            vm.BlockBackup = true;

            // 第一路关窗：进到备份里卡住（备份要跑几秒，这段时间窗口仍然可点）
            Task<bool> first = vm.CanCloseAsync();
            await vm.BackupStarted.Task;

            // 第二路：必须被 isClosing 闸挡住，既不保存也不再次备份
            bool second = await vm.CanCloseAsync();

            Assert.False(second);
            Assert.Equal(1, vm.BackupCount);

            // 第一路放行后仍然正常返回 true
            vm.ReleaseBackup();
            Assert.True(await first);
        }

        [Fact]
        public async Task CanCloseAsync_WhenDrawing_ShowsErrorAndKeepsWindowOpen()
        {
            var interaction = new FakeMapInteractionService { CurrentTask = BoardTask.Draw };
            var dialog = new NoopDialogService();
            using TestableMainWindowViewModel vm = CreateViewModel(interaction: interaction, dialog: dialog);

            bool canClose = await vm.CanCloseAsync();

            Assert.False(canClose);
            Assert.Contains("请先结束绘制", dialog.Errors);
        }

        [Fact]
        public async Task CanCloseAsync_ExportInProgress_KeepsWindowOpen()
        {
            var mapFileService = new FakeMapFileService { NextExportPath = @"C:\out.mbmpkg" };
            var layers = new TestLayerCollection();
            layers.SetLayersForTest(new FakeLayer("图层", GeometryType.Point, canEdit: true));
            // 导出动作里把 CanBeClosed 置为 false 的那段由 ExportAsync 负责，
            // 这里用一个“导出时不返回”的假实现模拟导出中
            mapFileService.BlockExport = true;
            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers, mapFileService: mapFileService);

            Task exporting = vm.ExportAsync(ExportMapType.MapPackage);
            bool canClose = await vm.CanCloseAsync();
            mapFileService.ReleaseExport();
            await exporting;

            Assert.False(canClose);
        }

        [Fact]
        public async Task LoadMbmpkgAsync_MissingFile_ShowsErrorAndDoesNotImport()
        {
            var dialog = new NoopDialogService();
            var mapFileService = new FakeMapFileService { NextImportPath = @"C:\whatever.mbmpkg" };
            using var directory = new TestDirectory();
            string missing = directory.GetPath("not-exists.mbmpkg");
            using TestableMainWindowViewModel vm = CreateViewModel(dialog: dialog, mapFileService: mapFileService);

            await vm.LoadMbmpkgAsync(missing);

            Assert.Single(dialog.Errors);
            Assert.StartsWith("找不到文件", dialog.Errors[0]);
            Assert.Empty(mapFileService.Imports);
            Assert.Empty(mapFileService.ChooseImportTypes);
        }

        [Fact]
        public async Task LoadMbmpkgAsync_UserDeclines_DoesNotImport()
        {
            var dialog = new NoopDialogService { YesNoResult = false };
            var mapFileService = new FakeMapFileService { NextImportPath = @"C:\whatever.mbmpkg" };
            using var directory = new TestDirectory();
            string existing = directory.CreateFile("map.mbmpkg", "fake");
            using TestableMainWindowViewModel vm = CreateViewModel(dialog: dialog, mapFileService: mapFileService);

            await vm.LoadMbmpkgAsync(existing);

            Assert.Empty(dialog.Errors);
            Assert.Empty(mapFileService.Imports);
        }

        [Fact]
        public async Task LoadMbmpkgAsync_UserConfirms_ImportsPackageOnce()
        {
            var dialog = new NoopDialogService { YesNoResult = true };
            var mapFileService = new FakeMapFileService { NextImportPath = @"C:\whatever.mbmpkg" };
            using var directory = new TestDirectory();
            string existing = directory.CreateFile("map.mbmpkg", "fake");
            using TestableMainWindowViewModel vm = CreateViewModel(dialog: dialog, mapFileService: mapFileService);

            await vm.LoadMbmpkgAsync(existing);

            // 关键：路径必须是调用方传进来的那个，且**没有**再弹一次文件选择框（B9 复核阻断项）
            Assert.Empty(mapFileService.ChooseImportTypes);
            (string Path, ImportMapType Type) import = Assert.Single(mapFileService.Imports);
            Assert.Equal(existing, import.Path);
            Assert.Equal(ImportMapType.MapPackageOverwrite, import.Type);
        }

        [Fact]
        public async Task ExportAsync_UserCancelsPath_DoesNotExport()
        {
            var mapFileService = new FakeMapFileService { NextExportPath = null };
            var layers = new TestLayerCollection();
            layers.SetLayersForTest(new FakeLayer("图层", GeometryType.Point, canEdit: true));
            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers, mapFileService: mapFileService);

            await vm.ExportAsync(ExportMapType.MapPackage);

            Assert.Equal([ExportMapType.MapPackage], mapFileService.ChooseExportTypes);
            Assert.Empty(mapFileService.Exports);
            // 取消后窗口必须恢复可关闭
            Assert.True(vm.CanBeClosed);
        }

        [Fact]
        public async Task ExportAsync_WithPath_ExportsOnce()
        {
            var mapFileService = new FakeMapFileService { NextExportPath = @"C:\out.mbmpkg" };
            var layers = new TestLayerCollection();
            layers.SetLayersForTest(new FakeLayer("图层", GeometryType.Point, canEdit: true));
            using TestableMainWindowViewModel vm = CreateViewModel(layers: layers, mapFileService: mapFileService);

            await vm.ExportAsync(ExportMapType.MapPackageRebuild);

            (string Path, ExportMapType Type) export = Assert.Single(mapFileService.Exports);
            Assert.Equal(@"C:\out.mbmpkg", export.Path);
            Assert.Equal(ExportMapType.MapPackageRebuild, export.Type);
            Assert.True(vm.CanBeClosed);
        }

        [Fact]
        public async Task ExportAsync_NoLayers_ShowsNotificationAndDoesNotExport()
        {
            var mapFileService = new FakeMapFileService { NextExportPath = @"C:\out.mbmpkg" };
            var notification = new RecordingNotificationService();
            using TestableMainWindowViewModel vm = CreateViewModel(
                mapFileService: mapFileService,
                notification: notification);

            await vm.ExportAsync(ExportMapType.MapPackage);

            Assert.Contains("没有任何数据", notification.Errors);
            Assert.Empty(mapFileService.ChooseExportTypes);
            Assert.Empty(mapFileService.Exports);
        }

        [Fact]
        public async Task ImportAsync_WithoutGdal_ShowsErrorAndDoesNotChoosePath()
        {
            var mapFileService = new FakeMapFileService { SupportsFileGeodatabase = false, NextImportPath = @"C:\in.shp" };
            var dialog = new NoopDialogService();
            using TestableMainWindowViewModel vm = CreateViewModel(dialog: dialog, mapFileService: mapFileService);

            await vm.ImportAsync(ImportMapType.Shapefile);

            Assert.Single(dialog.Errors);
            Assert.Contains("GDAL", dialog.Errors[0]);
            Assert.Empty(mapFileService.ChooseImportTypes);
        }

        [Fact]
        public async Task ImportAsync_WithoutGdal_WithExplicitPath_StillBlocksTypesThatNeedGdal()
        {
            // 守卫按**类型**判，不是「有没有传路径」：带路径的 Shapefile 在无 GDAL 构建里照样要提示。
            // 只有地图包/图层包（不需要 GDAL）才允许带路径进去。
            var mapFileService = new FakeMapFileService { SupportsFileGeodatabase = false };
            var dialog = new NoopDialogService();
            using TestableMainWindowViewModel vm = CreateViewModel(dialog: dialog, mapFileService: mapFileService);

            await vm.ImportAsync(ImportMapType.Shapefile, @"C:\in.shp");

            Assert.Single(dialog.Errors);
            Assert.Contains("GDAL", dialog.Errors[0]);
            Assert.Empty(mapFileService.Imports);
        }

        [Fact]
        public async Task ImportAsync_WithoutGdal_WithExplicitPath_AllowsMapPackage()
        {
            // .mbmpkg/.mblpkg 不需要 GDAL：无 GDAL 构建里双击地图包必须能打开（B9 复核阻断项的回归守卫）
            var mapFileService = new FakeMapFileService { SupportsFileGeodatabase = false };
            var dialog = new NoopDialogService();
            using TestableMainWindowViewModel vm = CreateViewModel(dialog: dialog, mapFileService: mapFileService);

            await vm.ImportAsync(ImportMapType.MapPackageOverwrite, @"C:\in.mbmpkg");

            Assert.Empty(dialog.Errors);
            (string Path, ImportMapType Type) import = Assert.Single(mapFileService.Imports);
            Assert.Equal(@"C:\in.mbmpkg", import.Path);
            Assert.Equal(ImportMapType.MapPackageOverwrite, import.Type);
        }

        [Fact]
        public async Task OpenFolderAsync_KnownTag_OpensMappedDirectory()
        {
            var mapFileService = new FakeMapFileService { ProgramDirectoryPath = @"C:\app" };
            using TestableMainWindowViewModel vm = CreateViewModel(mapFileService: mapFileService);

            await vm.OpenFolderAsync("2");

            Assert.Equal([@"C:\app"], mapFileService.OpenedFolders);
        }

        [Fact]
        public async Task OpenFolderAsync_UnknownTag_Throws()
        {
            using TestableMainWindowViewModel vm = CreateViewModel();

            await Assert.ThrowsAsync<ArgumentOutOfRangeException>(() => vm.OpenFolderAsync("9"));
        }

        private static InteractionStateChangedEventArgs CreateStateChanged(BoardTask task)
        {
            return new InteractionStateChangedEventArgs(
                task,
                MapBoard.Presentation.Models.EditMode.None,
                false,
                false,
                false,
                null,
                null);
        }

        private static FeaturesChangedEventArgs CreateHistoryEvent()
        {
            return new FeaturesChangedEventArgs(null, null, Array.Empty<Feature>(), null, FeaturesChangedSource.Edit);
        }

        private static TestableMainWindowViewModel CreateViewModel(
            MapLayerCollection layers = null,
            FakeMapInteractionService interaction = null,
            FakeMapFileService mapFileService = null,
            NoopDialogService dialog = null,
            RecordingNotificationService notification = null,
            NoopLoadingService loading = null,
            FakeSettingsService settings = null,
            MapBoard.IO.IFolderPaths folderPaths = null,
            FakeLogger logger = null)
        {
            var viewModel = new TestableMainWindowViewModel(
                layers ?? new TestLayerCollection(),
                interaction ?? new FakeMapInteractionService(),
                mapFileService ?? new FakeMapFileService(),
                dialog ?? new NoopDialogService(),
                notification ?? new RecordingNotificationService(),
                loading ?? new NoopLoadingService(),
                folderPaths ?? SharedFolderPaths,
                logger ?? new FakeLogger())
            {
                Settings = settings ?? new FakeSettingsService(),
            };
            return viewModel;
        }

        /// <summary>
        /// 带计次接缝的主窗口 ViewModel：图层配置保存与退出备份都会写盘，用例只能观察“调没调”。
        /// </summary>
        private sealed class TestableMainWindowViewModel : MainWindowViewModel
        {
            public TestableMainWindowViewModel(
                MapLayerCollection layers,
                IMapInteractionService interaction,
                IMapFileService mapFileService,
                IDialogService dialog,
                INotificationService notification,
                ILoadingService loading,
                MapBoard.IO.IFolderPaths folderPaths,
                ILoggerAdapter logger)
                : base(layers, interaction, mapFileService, dialog, notification, loading, folderPaths, logger)
            {
            }

            public int SaveLayerConfigurationCount { get; private set; }

            public int BackupCount { get; private set; }

            public int LastBackupMaxCount { get; private set; }

            protected override void SaveLayerConfiguration()
            {
                SaveLayerConfigurationCount++;
            }

            public bool BlockBackup { get; set; }

            public TaskCompletionSource<bool> BackupStarted { get; private set; }

            private TaskCompletionSource<bool> backupBlock;

            protected override async Task BackupOnExitAsync(int maxBackupCount)
            {
                BackupCount++;
                // 记的是生产代码**传进来**的值，不是自己再读一遍设置——否则断言恒真
                LastBackupMaxCount = maxBackupCount;
                if (BlockBackup)
                {
                    BackupStarted = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
                    backupBlock = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
                    BackupStarted.TrySetResult(true);
                    await backupBlock.Task;
                }
            }

            public void ReleaseBackup()
            {
                backupBlock?.TrySetResult(true);
            }
        }

        /// <summary>
        /// 可写图层集合：生产链路只能靠真实的移动地理数据库往集合里加图层，单测里用子类把受保护的
        /// 换表方法暴露出来。
        /// </summary>
        private sealed class TestLayerCollection : MapLayerCollection
        {
            public void SetLayersForTest(params ILayerInfo[] layers)
            {
                SetLayers(new ObservableCollection<ILayerInfo>(layers));
            }
        }

        /// <summary>
        /// 纯内存图层：几何类型与可编辑性可写，查询返回空结果。
        /// </summary>
        private sealed class FakeLayer : LayerInfo, IMapLayerInfo
        {
            public FakeLayer(string name, GeometryType geometryType, bool canEdit)
            {
                Name = name;
                Fields = [];
                Labels = [];
                GeometryType = geometryType;
                Interaction.CanEdit = canEdit;
            }

            public event EventHandler<FeaturesChangedEventArgs> FeaturesChanged;

            public event EventHandler Unattached;

            public bool CanEdit => Interaction.CanEdit;

            public GeometryType GeometryType { get; set; }

            public ObservableCollection<FeaturesChangedEventArgs> Histories { get; } = new ObservableCollection<FeaturesChangedEventArgs>();

            public bool IsLoaded => true;

            public FeatureLayer Layer => null;

            public long NumberOfFeatures => 0;

            /// <summary>
            /// 模拟几何类型变化（Esri 图层重新加载后会出现）。
            /// </summary>
            public void RaiseGeometryTypeChanged()
            {
                OnPropertyChanged(nameof(GeometryType));
            }

            public Task AddFeatureAsync(Feature feature, FeaturesChangedSource source) => Task.CompletedTask;

            public Task AddFeatureAsync(Feature feature, FeaturesChangedSource source, bool rebuildFeatures) => Task.CompletedTask;

            public Task<IEnumerable<Feature>> AddFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source)
                => Task.FromResult<IEnumerable<Feature>>(Array.Empty<Feature>());

            public Task<IEnumerable<Feature>> AddFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source, bool rebuildFeatures)
                => Task.FromResult<IEnumerable<Feature>>(Array.Empty<Feature>());

            public Feature CreateFeature() => null;

            public Feature CreateFeature(IEnumerable<KeyValuePair<string, object>> attributes, Geometry geometry) => null;

            public Task DeleteFeatureAsync(Feature feature, FeaturesChangedSource source) => Task.CompletedTask;

            public Task DeleteFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source) => Task.CompletedTask;

            public SymbolInfo GetDefaultSymbol() => SymbolInfo.DefaultPointSymbol;

            public Layer GetLayerForLayerList() => null;

            public Task LoadAsync() => Task.CompletedTask;

            public Task<Envelope> QueryExtentAsync(QueryParameters parameters) => Task.FromResult<Envelope>(null);

            public Task<FeatureQueryResult> QueryFeaturesAsync(QueryParameters parameters)
                => Task.FromResult<FeatureQueryResult>(null);

            public Task ReloadAsync(MapLayerCollection layers) => Task.CompletedTask;

            public Task UpdateFeatureAsync(UpdatedFeature feature, FeaturesChangedSource source) => Task.CompletedTask;

            public Task UpdateFeaturesAsync(IEnumerable<UpdatedFeature> features, FeaturesChangedSource source) => Task.CompletedTask;

            public Task DeleteAsync() => Task.CompletedTask;

            public void Dispose()
            {
            }
        }

        /// <summary>
        /// 地图文件服务的假实现：记录路径选择与动作调用。
        /// </summary>
        private sealed class FakeMapFileService : IMapFileService
        {
            private TaskCompletionSource<bool> exportBlock;

            public bool SupportsFileGeodatabase { get; set; } = true;

            public string ProgramDirectoryPath { get; set; } = @"C:\app";

            public string NextExportPath { get; set; }

            public string NextImportPath { get; set; }

            /// <summary>
            /// 为 true 时 <see cref="ExportAsync"/> 会一直等到 <see cref="ReleaseExport"/>，用来模拟“导出中”。
            /// </summary>
            public bool BlockExport { get; set; }

            public List<ExportMapType> ChooseExportTypes { get; } = new List<ExportMapType>();

            public List<ImportMapType> ChooseImportTypes { get; } = new List<ImportMapType>();

            public List<(string Path, ExportMapType Type)> Exports { get; } = new List<(string, ExportMapType)>();

            public List<(string Path, ImportMapType Type)> Imports { get; } = new List<(string, ImportMapType)>();

            public List<string> OpenedFolders { get; } = new List<string>();

            public void ReleaseExport()
            {
                exportBlock?.TrySetResult(true);
            }

            public Task<string> ChooseExportPathAsync(ExportMapType type)
            {
                ChooseExportTypes.Add(type);
                return Task.FromResult(NextExportPath);
            }

            public Task<string> ChooseImportPathAsync(ImportMapType type)
            {
                ChooseImportTypes.Add(type);
                return Task.FromResult(NextImportPath);
            }

            public async Task ExportAsync(string path, ExportMapType type)
            {
                Exports.Add((path, type));
                if (BlockExport)
                {
                    exportBlock = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
                    await exportBlock.Task;
                }
            }

            public Task ImportAsync(string path, ImportMapType type)
            {
                Imports.Add((path, type));
                return Task.CompletedTask;
            }

            public Task OpenFolderAsync(string path)
            {
                OpenedFolders.Add(path);
                return Task.CompletedTask;
            }
        }

        /// <summary>
        /// 遮罩的假实现：只记录文案。
        /// </summary>
        private sealed class NoopLoadingService : ILoadingService
        {
            public List<string> Messages { get; } = new List<string>();

            public IDisposable Begin(string message = null)
            {
                Messages.Add(message);
                return new Scope();
            }

            private sealed class Scope : IDisposable
            {
                public void Dispose()
                {
                }
            }
        }

        /// <summary>
        /// 轻量提示的假实现：记录错误文案。
        /// </summary>
        private sealed class RecordingNotificationService : INotificationService
        {
            public List<string> Errors { get; } = new List<string>();

            public Task ShowAsync(string text, NotificationLevel level = NotificationLevel.Info)
            {
                return Task.CompletedTask;
            }

            public Task ShowErrorAsync(string text)
            {
                Errors.Add(text);
                return Task.CompletedTask;
            }
        }
    }
}