using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="TrackingBarViewModel"/> 的契约测试：三行文案（时长/里程/速度）、
    /// 公里阈值、无速度时的“未知”退化，以及轨迹服务事件驱动的属性通知。
    /// </summary>
    public class MobileTrackingBarViewModelTests
    {
        [Fact]
        public void InitialState_NotRunning_ShowsZeroAndNotRecording()
        {
            TrackingBarViewModel viewModel = new TrackingBarViewModel(new FakeTrackService());

            Assert.False(viewModel.IsRunning);
            Assert.Equal("00:00:00", viewModel.DurationText);
            Assert.Equal("0 m", viewModel.DistanceText);
            Assert.Equal("未记录", viewModel.StatusText);
        }

        [Fact]
        public void DurationText_FormatsAsHoursMinutesSeconds()
        {
            FakeTrackService track = new FakeTrackService();
            TrackingBarViewModel viewModel = new TrackingBarViewModel(track);

            track.SimulateRunning(duration: new TimeSpan(1, 2, 3));

            Assert.Equal("01:02:03", viewModel.DurationText);
        }

        [Fact]
        public void DistanceText_AtOneKilometer_StillUsesMeters()
        {
            FakeTrackService track = new FakeTrackService();
            TrackingBarViewModel viewModel = new TrackingBarViewModel(track);

            track.SimulateRunning(distance: 1000);

            Assert.Equal("1000 m", viewModel.DistanceText);
        }

        [Fact]
        public void DistanceText_OverOneKilometer_UsesTwoDecimalKilometers()
        {
            FakeTrackService track = new FakeTrackService();
            TrackingBarViewModel viewModel = new TrackingBarViewModel(track);

            track.SimulateRunning(distance: 2500);

            Assert.Equal("2.50 km", viewModel.DistanceText);
        }

        [Fact]
        public void StatusText_RunningWithSpeed_ShowsMetersPerSecondAndKilometersPerHour()
        {
            FakeTrackService track = new FakeTrackService
            {
                CurrentSpeed = 2.5,
            };
            TrackingBarViewModel viewModel = new TrackingBarViewModel(track);

            track.SimulateRunning();

            // 与迁移前的浮条一致：m/s 与 km/h 并列显示
            Assert.Equal("2.5 m/s   9.0 km/h", viewModel.StatusText);
        }

        [Fact]
        public void StatusText_RunningWithoutSpeed_ShowsUnknown()
        {
            FakeTrackService track = new FakeTrackService
            {
                GnssStatus = new GnssStatusInfo { Fixed = 5, Total = 9 },
            };
            TrackingBarViewModel viewModel = new TrackingBarViewModel(track);

            track.SimulateRunning();

            // 没有速度时与迁移前一致显示“未知”，卫星定值数不再顶替速度显示
            Assert.Equal("未知", viewModel.StatusText);
        }

        [Fact]
        public void RunningChange_RaisesAllDisplayedPropertyNotifications()
        {
            FakeTrackService track = new FakeTrackService();
            TrackingBarViewModel viewModel = new TrackingBarViewModel(track);
            List<string> changed = new List<string>();
            viewModel.PropertyChanged += (sender, e) => changed.Add(e.PropertyName);

            track.SimulateRunning();

            Assert.True(viewModel.IsRunning);
            Assert.Contains(nameof(TrackingBarViewModel.IsRunning), changed);
            Assert.Contains(nameof(TrackingBarViewModel.DurationText), changed);
            Assert.Contains(nameof(TrackingBarViewModel.DistanceText), changed);
            Assert.Contains(nameof(TrackingBarViewModel.StatusText), changed);
        }

        [Fact]
        public void Stop_AfterRunning_ReturnsToNotRecordingState()
        {
            FakeTrackService track = new FakeTrackService();
            TrackingBarViewModel viewModel = new TrackingBarViewModel(track);
            track.SimulateRunning(duration: new TimeSpan(0, 0, 30));

            track.Stop();

            Assert.False(viewModel.IsRunning);
            Assert.Equal("未记录", viewModel.StatusText);
        }

        [Fact]
        public void Constructor_NullTrackService_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => new TrackingBarViewModel(null));
        }
    }
}
