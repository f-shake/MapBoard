using MapBoard.IO.Formats.Gps;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using System.Xml;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="TrackViewModel"/> 与 <see cref="GpxFileItem"/> 的契约测试：
    /// GPX 列表枚举（缺失/空目录/坏文件/50 条上限）、记录状态与“继续上次”、开始/停止/继续命令、
    /// 打开与转换为图层、删除（单条/删除更早）、保存事件、记录异常、详情文案与退订。
    /// </summary>
    /// <remarks>
    /// 目录指向 <see cref="FakeMobileStoragePaths"/> 的临时目录；GPX 内容是最小合法 XML，不涉及地图控件。
    /// 地图动作由 <see cref="FakeTrackMapHost"/> 记录，真实叠加/转图层由真机手测覆盖。
    /// </remarks>
    public class MobileTrackViewModelTests
    {
        private const string ValidGpx = "<?xml version=\"1.0\" encoding=\"utf-8\"?><gpx version=\"1.1\" creator=\"MapBoardTests\"></gpx>";

        private const string NamedGpx = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n<gpx version=\"1.1\" creator=\"MapBoardTests\">\r\n  <metadata>\r\n    <name>轨迹一</name>\r\n  </metadata>\r\n</gpx>";

        private sealed class Context : IDisposable
        {
            public FakeTrackService Track { get; } = new FakeTrackService();

            public FakeMobileStoragePaths Paths { get; } = new FakeMobileStoragePaths();

            public NoopDialogService Dialogs { get; } = new NoopDialogService();

            public FakeLoadingService Loading { get; } = new FakeLoadingService();

            public FakeNotificationService Notifications { get; } = new FakeNotificationService();

            public FakeMobileShell Shell { get; } = new FakeMobileShell();

            public FakeTrackMapHost Host { get; } = new FakeTrackMapHost();

            public TrackViewModel Create(bool attachMapHost = true)
            {
                TrackViewModel viewModel = new TrackViewModel(Track, Paths, Dialogs, Loading, Notifications, Shell);
                if (attachMapHost)
                {
                    viewModel.MapHost = Host;
                }
                return viewModel;
            }

            public string WriteGpx(string fileName, string content = ValidGpx, DateTime? lastWriteTime = null)
            {
                Directory.CreateDirectory(Paths.TrackPath);
                string path = Path.Combine(Paths.TrackPath, fileName);
                File.WriteAllText(path, content);
                if (lastWriteTime.HasValue)
                {
                    File.SetLastWriteTime(path, lastWriteTime.Value);
                }
                return path;
            }

            public string DeletedPath(string fileName)
            {
                return Path.Combine(Paths.TrackPath, "deleted", fileName);
            }

            public void Dispose()
            {
                Paths.Dispose();
            }
        }

        [Fact]
        public void Constructor_NullArguments_Throw()
        {
            using Context context = new();

            Assert.Throws<ArgumentNullException>(() => new TrackViewModel(null, context.Paths, context.Dialogs, context.Loading, context.Notifications, context.Shell));
            Assert.Throws<ArgumentNullException>(() => new TrackViewModel(context.Track, null, context.Dialogs, context.Loading, context.Notifications, context.Shell));
            Assert.Throws<ArgumentNullException>(() => new TrackViewModel(context.Track, context.Paths, null, context.Loading, context.Notifications, context.Shell));
            Assert.Throws<ArgumentNullException>(() => new TrackViewModel(context.Track, context.Paths, context.Dialogs, null, context.Notifications, context.Shell));
            Assert.Throws<ArgumentNullException>(() => new TrackViewModel(context.Track, context.Paths, context.Dialogs, context.Loading, null, context.Shell));
            Assert.Throws<ArgumentNullException>(() => new TrackViewModel(context.Track, context.Paths, context.Dialogs, context.Loading, context.Notifications, null));
        }

        [Fact]
        public void InitialState_EmptyListAndUnknownDetails()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            Assert.Empty(viewModel.GpxFiles);
            Assert.Null(viewModel.Status);
            Assert.False(viewModel.IsRunning);
            Assert.True(viewModel.IsNotRunning);
            Assert.False(viewModel.CanResume);
            Assert.Equal("08:00:00", viewModel.StartTimeText);
            Assert.Equal("00:00:00", viewModel.DurationText);
            Assert.Equal(0, viewModel.PointsCount);
            Assert.Equal("0 m", viewModel.DistanceText);
            Assert.Equal("未知", viewModel.GnssStatusText);
            Assert.Equal("未知", viewModel.LocationText);
            Assert.Equal("未知", viewModel.AltitudeText);
            Assert.Equal("未知", viewModel.SpeedText);
            Assert.Equal("未知", viewModel.CourseText);
            Assert.Equal("未知", viewModel.AccuracyText);
        }

        [Fact]
        public async Task LoadGpxFilesAsync_MissingDirectory_SetsPermissionHint()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            await viewModel.LoadGpxFilesAsync();

            Assert.Empty(viewModel.GpxFiles);
            Assert.Equal("轨迹目录不存在，请检查存储权限", viewModel.Status);
        }

        [Fact]
        public async Task LoadGpxFilesAsync_EmptyDirectory_ClearsStatus()
        {
            using Context context = new();
            context.Paths.EnsureDirectories();
            TrackViewModel viewModel = context.Create();

            await viewModel.LoadGpxFilesAsync();

            Assert.Empty(viewModel.GpxFiles);
            Assert.Null(viewModel.Status);
        }

        [Fact]
        public async Task LoadGpxFilesAsync_LoadsFilesOrderedByPathDescending()
        {
            using Context context = new();
            context.WriteGpx("track_a.gpx");
            context.WriteGpx("track_b.gpx");
            TrackViewModel viewModel = context.Create();

            await viewModel.LoadGpxFilesAsync();

            Assert.Equal(new[] { "track_b", "track_a" }, viewModel.GpxFiles.Select(p => p.Name).ToArray());
            Assert.Null(viewModel.Status);
        }

        [Fact]
        public async Task LoadGpxFilesAsync_UnreadableFile_KeepsItemAndCountsFailureInStatus()
        {
            using Context context = new();
            context.WriteGpx("track_ok.gpx");
            context.WriteGpx("track_bad.gpx", "");
            TrackViewModel viewModel = context.Create();

            await viewModel.LoadGpxFilesAsync();

            Assert.Equal(2, viewModel.GpxFiles.Count);
            Assert.Equal("1 个轨迹文件无法读取", viewModel.Status);
        }

        [Fact]
        public async Task LoadGpxFilesAsync_MoreThanFifty_KeepsFiftyNewestByPath()
        {
            using Context context = new();
            for (int i = 0; i < 55; i++)
            {
                context.WriteGpx($"track_{i:00}.gpx");
            }
            TrackViewModel viewModel = context.Create();

            await viewModel.LoadGpxFilesAsync();

            Assert.Equal(50, viewModel.GpxFiles.Count);
            Assert.Equal("track_54", viewModel.GpxFiles[0].Name);
            Assert.DoesNotContain(viewModel.GpxFiles, p => p.Name == "track_04");
            Assert.Equal("仅显示最近 50 条", viewModel.Status);
        }

        [Fact]
        public async Task LoadGpxFilesAsync_OverFiftyAndFailures_JoinsBothMessages()
        {
            using Context context = new();
            for (int i = 0; i < 55; i++)
            {
                context.WriteGpx($"track_{i:00}.gpx");
            }
            // 文件名要落在倒序前 50 条内，才能被解析并计入失败数
            context.WriteGpx("track_99_bad.gpx", "");
            TrackViewModel viewModel = context.Create();

            await viewModel.LoadGpxFilesAsync();

            Assert.Equal("仅显示最近 50 条；1 个轨迹文件无法读取", viewModel.Status);
        }

        [Fact]
        public void RunningState_FollowsTrackServiceAndRefreshesResumeAvailability()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            context.Track.SimulateRunning();
            Assert.True(viewModel.IsRunning);
            Assert.False(viewModel.IsNotRunning);
            Assert.False(viewModel.CanResume);

            context.Track.Stop();
            Assert.False(viewModel.IsRunning);
            Assert.True(viewModel.IsNotRunning);
        }

        [Fact]
        public async Task CanResume_TrueOnlyWhenStoppedAndListIsNotEmpty()
        {
            using Context context = new();
            context.WriteGpx("track_a.gpx");
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();

            Assert.True(viewModel.CanResume);

            context.Track.SimulateRunning();
            Assert.False(viewModel.CanResume);

            context.Track.Stop();
            Assert.True(viewModel.CanResume);
        }

        [Fact]
        public async Task StartCommand_StartsRecordingAndClosesPanel()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            await viewModel.StartCommand.ExecuteAsync(null);

            Assert.Equal(1, context.Track.StartCount);
            Assert.True(viewModel.IsRunning);
            Assert.Equal(1, context.Shell.CloseCount);
        }

        [Fact]
        public async Task StopCommand_StopsRecording()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();
            context.Track.SimulateRunning();

            await viewModel.StopCommand.ExecuteAsync(null);

            Assert.Equal(1, context.Track.StopCount);
            Assert.False(viewModel.IsRunning);
        }

        [Fact]
        public async Task ResumeCommand_WithoutFiles_ShowsInfoAndDoesNotStart()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();

            await viewModel.ResumeCommand.ExecuteAsync(null);

            Assert.Contains("无法继续", context.Dialogs.Infos);
            Assert.Equal(0, context.Track.StartCount);
        }

        [Fact]
        public async Task ResumeCommand_WithFiles_SetsResumePathAndStarts()
        {
            using Context context = new();
            context.WriteGpx("track_a.gpx");
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();

            await viewModel.ResumeCommand.ExecuteAsync(null);

            Assert.Equal(viewModel.GpxFiles[0].FilePath, context.Track.ResumeGpx);
            Assert.Equal(1, context.Track.StartCount);
            Assert.Equal(1, context.Shell.CloseCount);
            Assert.Single(context.Loading.Messages);
        }

        [Fact]
        public async Task RefreshCommand_WithStatus_ShowsNotificationAndRefreshesRunningState()
        {
            using Context context = new();
            context.Track.SimulateRunning();
            TrackViewModel viewModel = context.Create();

            await viewModel.RefreshCommand.ExecuteAsync(null);

            Assert.Equal("轨迹目录不存在，请检查存储权限", Assert.Single(context.Notifications.Messages));
            Assert.True(viewModel.IsRunning);
        }

        [Fact]
        public async Task RefreshCommand_WithoutStatus_DoesNotNotify()
        {
            using Context context = new();
            context.Paths.EnsureDirectories();
            TrackViewModel viewModel = context.Create();

            await viewModel.RefreshCommand.ExecuteAsync(null);

            Assert.Empty(context.Notifications.Messages);
            Assert.Null(viewModel.Status);
        }

        [Fact]
        public void ClearOverlayCommand_ClearsHostAndClosesPanel()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            viewModel.ClearOverlayCommand.Execute(null);

            Assert.Equal(1, context.Host.ClearOverlayCount);
            Assert.Equal(1, context.Shell.CloseCount);
        }

        [Fact]
        public void ClearOverlayCommand_WithoutMapHost_DoesNotThrow()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create(attachMapHost: false);

            viewModel.ClearOverlayCommand.Execute(null);

            Assert.Equal(1, context.Shell.CloseCount);
        }

        [Fact]
        public async Task OpenGpxFileCommand_EmptyPath_DoesNothing()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            await viewModel.OpenGpxFileCommand.ExecuteAsync("");

            Assert.Equal(0, context.Dialogs.ActionSheetCallCount);
        }

        [Fact]
        public async Task OpenGpxFileCommand_OverlayChoice_LoadsOverlayIntoHost()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            context.Dialogs.ActionSheetResult = 0;
            TrackViewModel viewModel = context.Create();

            await viewModel.OpenGpxFileCommand.ExecuteAsync(path);

            GpxDocument overlay = Assert.Single(context.Host.Overlays);
            Assert.Equal(path, overlay.FilePath);
            Assert.Equal(1, context.Shell.CloseCount);
        }

        [Fact]
        public async Task OpenGpxFileCommand_ConvertChoice_ConvertsToLayer()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            context.Dialogs.ActionSheetResult = 1;
            TrackViewModel viewModel = context.Create();

            await viewModel.OpenGpxFileCommand.ExecuteAsync(path);

            Assert.Equal(path, Assert.Single(context.Host.ConvertedPaths));
            Assert.Empty(context.Host.Overlays);
            Assert.Equal(1, context.Shell.CloseCount);
        }

        [Fact]
        public async Task OpenGpxFileCommand_OverlayWithoutMapHost_ShowsError()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            context.Dialogs.ActionSheetResult = 0;
            TrackViewModel viewModel = context.Create(attachMapHost: false);

            await viewModel.OpenGpxFileCommand.ExecuteAsync(path);

            Assert.Contains("地图尚未加载完成", context.Dialogs.Errors);
            Assert.Equal(0, context.Shell.CloseCount);
        }

        [Fact]
        public async Task OpenGpxFileCommand_ConvertWithoutMapHost_ShowsErrorAfterClosingPanel()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            context.Dialogs.ActionSheetResult = 1;
            TrackViewModel viewModel = context.Create(attachMapHost: false);

            await viewModel.OpenGpxFileCommand.ExecuteAsync(path);

            Assert.Contains("地图尚未加载完成", context.Dialogs.Errors);
            // 迁移前的观感：转图层先收面板再转换，转换失败时面板已经收起
            Assert.Equal(1, context.Shell.CloseCount);
        }

        [Fact]
        public async Task LoadGpxFileCommand_NullItem_DoesNothing()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            await viewModel.LoadGpxFileCommand.ExecuteAsync(null);

            Assert.Equal(0, context.Dialogs.ActionSheetCallCount);
        }

        [Fact]
        public async Task DeleteGpxFileCommand_Declined_KeepsFile()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            context.Dialogs.YesNoResult = false;
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();

            await viewModel.DeleteGpxFileCommand.ExecuteAsync(viewModel.GpxFiles[0]);

            Assert.True(File.Exists(path));
            Assert.Single(viewModel.GpxFiles);
        }

        [Fact]
        public async Task DeleteGpxFileCommand_Confirmed_MovesFileIntoDeletedDirectoryAndRefreshes()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            context.Dialogs.YesNoResult = true;
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();

            await viewModel.DeleteGpxFileCommand.ExecuteAsync(viewModel.GpxFiles[0]);

            Assert.False(File.Exists(path));
            Assert.True(File.Exists(context.DeletedPath("track_a.gpx")));
            Assert.Empty(viewModel.GpxFiles);
        }

        [Fact]
        public async Task DeleteGpxFileCommand_MissingFile_NotifiesAlreadyGone()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            context.Dialogs.YesNoResult = true;
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();
            File.Delete(path);

            await viewModel.DeleteGpxFileCommand.ExecuteAsync(viewModel.GpxFiles[0]);

            Assert.Contains("文件已不存在，列表已刷新", context.Notifications.Messages);
            Assert.Empty(viewModel.GpxFiles);
        }

        [Fact]
        public async Task DeleteGpxFilesBeforeCommand_DeletesChosenAndOlderFiles()
        {
            using Context context = new();
            context.WriteGpx("track_a.gpx", lastWriteTime: new DateTime(2026, 1, 1, 8, 0, 0));
            context.WriteGpx("track_b.gpx", lastWriteTime: new DateTime(2026, 1, 2, 8, 0, 0));
            context.WriteGpx("track_c.gpx", lastWriteTime: new DateTime(2026, 1, 3, 8, 0, 0));
            context.Dialogs.YesNoResult = true;
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();
            GpxFileItem target = viewModel.GpxFiles.Single(p => p.Name == "track_b");

            await viewModel.DeleteGpxFilesBeforeCommand.ExecuteAsync(target);

            Assert.Equal("track_c", Assert.Single(viewModel.GpxFiles).Name);
            Assert.True(File.Exists(context.DeletedPath("track_a.gpx")));
            Assert.True(File.Exists(context.DeletedPath("track_b.gpx")));
            Assert.False(File.Exists(context.DeletedPath("track_c.gpx")));
        }

        [Fact]
        public async Task DeleteGpxFileCommand_NullItem_DoesNothing()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            await viewModel.DeleteGpxFileCommand.ExecuteAsync(null);

            Assert.Empty(context.Dialogs.Infos);
            Assert.Empty(context.Dialogs.Errors);
        }

        [Fact]
        public async Task GpxSaved_WhileRunning_InsertsNewFileAtTopWithoutOverlay()
        {
            using Context context = new();
            context.WriteGpx("track_old.gpx");
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();
            context.Track.SimulateRunning();
            string newPath = context.WriteGpx("track_new.gpx");

            context.Track.RaiseGpxSaved(newPath);

            Assert.Equal(2, viewModel.GpxFiles.Count);
            Assert.Equal(newPath, viewModel.GpxFiles[0].FilePath);
            Assert.Empty(context.Host.Overlays);
        }

        [Fact]
        public async Task GpxSaved_ForExistingFirstFile_ReplacesItInsteadOfDuplicating()
        {
            using Context context = new();
            string path = context.WriteGpx("track_a.gpx");
            TrackViewModel viewModel = context.Create();
            await viewModel.LoadGpxFilesAsync();
            context.Track.SimulateRunning();
            GpxFileItem loaded = viewModel.GpxFiles[0];

            context.Track.RaiseGpxSaved(path);
            GpxFileItem firstReplacement = viewModel.GpxFiles[0];
            Assert.Single(viewModel.GpxFiles);
            Assert.NotSame(loaded, firstReplacement);
            Assert.Equal(path, firstReplacement.FilePath);

            context.Track.RaiseGpxSaved(path);

            Assert.Single(viewModel.GpxFiles);
            Assert.NotSame(firstReplacement, viewModel.GpxFiles[0]);
        }

        [Fact]
        public void Faulted_ShowsErrorDialog()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            context.Track.RaiseFaulted(new InvalidOperationException("记录异常"));

            Assert.Contains("记录异常", context.Dialogs.Errors);
        }

        [Fact]
        public void Dispose_UnsubscribesServiceEventsAndClearsMapHost()
        {
            using Context context = new();
            TrackViewModel viewModel = context.Create();

            viewModel.Dispose();
            context.Track.SimulateRunning();

            Assert.False(viewModel.IsRunning);
            Assert.Null(viewModel.MapHost);
        }

        [Fact]
        public void DetailTexts_FormatValuesFromTrackService()
        {
            using Context context = new();
            context.Track.CurrentLocation = new TrackLocationSnapshot
            {
                Longitude = 116.397,
                Latitude = 39.909,
                Altitude = 45.5,
                Accuracy = 3.04,
                Speed = 2.5,
                Course = 90,
            };
            context.Track.GnssStatus = new MapBoard.Model.GnssStatusInfo { Fixed = 5, Total = 9 };
            TrackViewModel viewModel = context.Create();

            context.Track.SimulateRunning(duration: new TimeSpan(2, 3, 4), distance: 1500, points: 7);

            Assert.Equal("02:03:04", viewModel.DurationText);
            Assert.Equal(7, viewModel.PointsCount);
            Assert.Equal("1.50 km", viewModel.DistanceText);
            Assert.Equal("5 / 9", viewModel.GnssStatusText);
            Assert.Equal("116.39700°E 39.90900°N", viewModel.LocationText);
            Assert.Equal("45.5 m", viewModel.AltitudeText);
            Assert.Equal("2.5 m/s   9.0 km/h", viewModel.SpeedText);
            Assert.Equal("90.0°  东", viewModel.CourseText);
            Assert.Equal("3.0 m (H)", viewModel.AccuracyText);
        }

        [Fact]
        public void DetailTexts_NullLocationFields_ShowUnknown()
        {
            using Context context = new();
            context.Track.CurrentLocation = new TrackLocationSnapshot
            {
                Longitude = -0.1276,
                Latitude = -33.8688,
            };
            TrackViewModel viewModel = context.Create();

            context.Track.SimulateRunning();

            Assert.Equal("0.12760°W 33.86880°S", viewModel.LocationText);
            Assert.Equal("未知", viewModel.AltitudeText);
            Assert.Equal("未知", viewModel.SpeedText);
            Assert.Equal("未知", viewModel.CourseText);
            Assert.Equal("未知", viewModel.AccuracyText);
        }

        [Theory]
        [InlineData(0d, "0.0°  北")]
        [InlineData(45d, "45.0°  东北")]
        [InlineData(90d, "90.0°  东")]
        [InlineData(135d, "135.0°  东南")]
        [InlineData(180d, "180.0°  南")]
        [InlineData(225d, "225.0°  西南")]
        [InlineData(270d, "270.0°  西")]
        [InlineData(315d, "315.0°  西北")]
        [InlineData(350d, "350.0°  北")]
        public void CourseText_MapsAngleToSixteenDirectionName(double course, string expected)
        {
            using Context context = new();
            context.Track.CurrentLocation = new TrackLocationSnapshot
            {
                Longitude = 116,
                Latitude = 39,
                Course = course,
            };
            TrackViewModel viewModel = context.Create();

            context.Track.SimulateRunning();

            Assert.Equal(expected, viewModel.CourseText);
        }

        [Fact]
        public async Task OnPanelOpenedAsync_RefreshesRunningStateAndReloadsList()
        {
            using Context context = new();
            context.WriteGpx("track_a.gpx");
            TrackViewModel viewModel = context.Create();
            context.Track.SimulateRunning();

            await viewModel.OnPanelOpenedAsync();

            Assert.True(viewModel.IsRunning);
            Assert.Single(viewModel.GpxFiles);
            Assert.Null(viewModel.Status);
        }

        [Fact]
        public void GpxFileItem_EmptyOrNullPath_ThrowsArgumentException()
        {
            Assert.Throws<ArgumentException>(() => new GpxFileItem(""));
            Assert.Throws<ArgumentException>(() => new GpxFileItem(null));
        }

        [Fact]
        public async Task GpxFileItem_ExposesFileInfoAndLoadsMetadata()
        {
            using Context context = new();
            DateTime lastWriteTime = new DateTime(2026, 12, 3, 10, 30, 0);
            string path = context.WriteGpx("track_a.gpx", NamedGpx, lastWriteTime);

            GpxFileItem item = new GpxFileItem(path);

            Assert.Equal(path, item.FilePath);
            Assert.Equal("track_a", item.Name);
            Assert.Equal(lastWriteTime, item.Time);
            Assert.Equal(lastWriteTime, item.Gpx.Time);

            await item.LoadGpxAsync();

            Assert.Equal("轨迹一", item.Gpx.Name);
            // R11：文件没有 <time>，加载后要保留文件时间，不能变成 0001-01-01
            Assert.Equal(lastWriteTime, item.Gpx.Time);
        }

        [Fact]
        public async Task GpxFileItem_LoadGpxAsync_UsesParsedTimeWhenPresent()
        {
            using Context context = new();
            DateTime lastWriteTime = new DateTime(2026, 12, 3, 10, 30, 0);
            const string timeGpx = "<?xml version=\"1.0\" encoding=\"utf-8\"?><gpx version=\"1.1\" creator=\"MapBoardTests\">" +
                "<metadata><name>轨迹二</name><time>2026-12-03T02:30:00.000Z</time></metadata></gpx>";
            string path = context.WriteGpx("track_time.gpx", timeGpx, lastWriteTime);

            GpxFileItem item = new GpxFileItem(path);
            await item.LoadGpxAsync();

            Assert.Equal("轨迹二", item.Gpx.Name);
            Assert.Equal(new DateTime(2026, 12, 3, 2, 30, 0, DateTimeKind.Utc).ToUniversalTime(), item.Gpx.Time.ToUniversalTime());
            // 文件时间本身不变（列表排序仍按它）
            Assert.Equal(lastWriteTime, item.Time);
        }

        [Fact]
        public async Task GpxFileItem_InvalidFile_LoadMetadataThrowsXmlException()
        {
            using Context context = new();
            string path = context.WriteGpx("track_bad.gpx", "");

            GpxFileItem item = new GpxFileItem(path);
            await Assert.ThrowsAsync<XmlException>(() => item.LoadGpxAsync());
        }
    }
}
