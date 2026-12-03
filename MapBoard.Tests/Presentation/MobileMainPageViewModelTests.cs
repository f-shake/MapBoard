using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using System.IO;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="MainPageViewModel"/> 的契约测试：菜单业务、测量入口、按图层缩放、崩溃提示、退出流程与浮条可见性。
    /// </summary>
    public class MobileMainPageViewModelTests
    {
        private sealed class Context : System.IDisposable
        {
            public FakeMobileShell Shell { get; } = new();

            public FakeMobileMapService Map { get; } = new();

            public FakeTrackService Track { get; } = new();

            public FakeNavigator Navigator { get; } = new();

            public NoopDialogService Dialogs { get; } = new();

            public FakeLoadingService Loading { get; } = new();

            public FakeMobileSettings Settings { get; } = new();

            public FakeMobileStoragePaths Paths { get; } = new();

            public MainPageViewModel Create()
            {
                return new MainPageViewModel(Shell, Map, Track, Navigator, Dialogs, Loading, Settings, Paths);
            }

            public void Dispose()
            {
                Paths.Dispose();
            }
        }

        [Fact]
        public async Task StartMeasure_BeforeMapLoaded_ShowsToastInsteadOfMeasuring()
        {
            using Context context = new();
            context.Map.IsLoaded = false;
            MainPageViewModel viewModel = context.Create();

            await viewModel.StartMeasureAsync(true);

            Assert.Single(context.Shell.Toasts);
            Assert.Equal(0, context.Map.MeasureLengthCount);
        }

        [Fact]
        public async Task MeasureMenu_DispatchesToLengthAndArea()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            await viewModel.HandleMeterMenuAsync(0);
            await viewModel.HandleMeterMenuAsync(1);

            Assert.Equal(1, context.Map.MeasureLengthCount);
            Assert.Equal(1, context.Map.MeasureAreaCount);
        }

        [Fact]
        public async Task MeasureMenu_UnknownIndex_DoesNothing()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            await viewModel.HandleMeterMenuAsync(9);

            Assert.Equal(0, context.Map.MeasureLengthCount);
            Assert.Equal(0, context.Map.MeasureAreaCount);
        }

        [Fact]
        public void GetZoomTargets_WithoutLayers_OnlyContainsAll()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            var targets = viewModel.GetZoomTargets();

            Assert.Single(targets);
            Assert.Equal("全部", targets[0]);
        }

        [Fact]
        public async Task ZoomToTarget_WithoutVisibleLayers_ShowsToast()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            await viewModel.ZoomToTargetAsync(0);

            Assert.Single(context.Shell.Toasts);
            Assert.Empty(context.Map.ZoomedToLengths);
        }

        [Fact]
        public async Task ConfirmAndExit_WhenNotRecording_ExitsDirectly()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            await viewModel.ConfirmAndExitAsync();

            Assert.Equal(1, context.Navigator.ExitCount);
            Assert.Equal(0, context.Track.StopCount);
        }

        [Fact]
        public async Task ConfirmAndExit_WhenRecording_Declined_StaysAndKeepsRecording()
        {
            using Context context = new();
            context.Track.SimulateRunning();
            context.Dialogs.YesNoResult = false;
            MainPageViewModel viewModel = context.Create();

            await viewModel.ConfirmAndExitAsync();

            Assert.Equal(0, context.Navigator.ExitCount);
            Assert.Equal(0, context.Track.StopCount);
            Assert.True(context.Track.IsRunning);
        }

        [Fact]
        public async Task ConfirmAndExit_WhenRecording_Accepted_StopsThenExits()
        {
            using Context context = new();
            context.Track.SimulateRunning();
            context.Dialogs.YesNoResult = true;
            MainPageViewModel viewModel = context.Create();

            await viewModel.ConfirmAndExitAsync();

            Assert.Equal(1, context.Track.StopCount);
            Assert.Equal(1, context.Navigator.ExitCount);
        }

        [Fact]
        public void TrackRunningChanged_OpensAndClosesTrackBar()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            context.Track.SimulateRunning();
            Assert.True(viewModel.IsTrackBarVisible);
            Assert.True(context.Shell.IsPanelOpen(MapBoard.Presentation.Services.MobilePanel.TrackBar));

            context.Track.Stop();
            Assert.False(viewModel.IsTrackBarVisible);
            Assert.False(context.Shell.IsPanelOpen(MapBoard.Presentation.Services.MobilePanel.TrackBar));
        }

        [Fact]
        public void MapStatusChanged_OpensEditBarOnlyForSelectOrDraw()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            context.Map.RaiseStatus(MapViewStatus.Select);
            Assert.True(viewModel.IsEditBarVisible);

            context.Map.RaiseStatus(MapViewStatus.Measure);
            Assert.False(viewModel.IsEditBarVisible);
            Assert.False(context.Shell.IsPanelOpen(MapBoard.Presentation.Services.MobilePanel.EditBar));
        }

        [Fact]
        public async Task CheckCrash_NewCrashLog_ShowsOnceAndRemembersFile()
        {
            using Context context = new();
            context.Paths.EnsureDirectories();
            string path = Path.Combine(context.Paths.LogsPath, "Crash_20261203_100000.log");
            await File.WriteAllTextAsync(path, "崩溃详情");
            MainPageViewModel viewModel = context.Create();

            await viewModel.CheckCrashAsync();

            Assert.Single(context.Dialogs.Infos);
            Assert.Equal(path, context.Settings.LastCrashFile);
            Assert.Equal(1, context.Settings.SaveCount);

            await viewModel.CheckCrashAsync();
            Assert.Single(context.Dialogs.Infos);
        }

        [Fact]
        public async Task CheckCrash_NoLogDirectory_DoesNothing()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            await viewModel.CheckCrashAsync();

            Assert.Empty(context.Dialogs.Infos);
            Assert.Null(context.Settings.LastCrashFile);
        }

        [Fact]
        public async Task Initialize_RequestsBothPermissionsAndInitializesLocation()
        {
            using Context context = new();
            MainPageViewModel viewModel = context.Create();

            await viewModel.InitializeAsync();

            Assert.Equal(1, context.Map.InitializeLocationCount);
            Assert.True(context.Shell.LocationPermissionGranted);
        }
    }
}
