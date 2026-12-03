using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="SettingViewModel"/> 的契约测试：三个数值项的初值、下限 0/0/1、
    /// 非数字与空串、行内红字、错误文案、Apply 写回落盘，以及取消时开关的恢复。
    /// </summary>
    public class MobileSettingViewModelTests
    {
        /// <summary>
        /// 默认设置：距离 2、时间间隔 2、通知间隔 10（见 <see cref="FakeMobileSettings"/>）。
        /// </summary>
        private static SettingViewModel CreateViewModel(FakeMobileSettings settings = null)
        {
            return new SettingViewModel(settings ?? new FakeMobileSettings());
        }

        [Fact]
        public void Constructor_SeedsTextsFromSettings()
        {
            SettingViewModel viewModel = CreateViewModel(new FakeMobileSettings
            {
                TrackMinDistance = 7,
                TrackMinTimeSpan = 8,
                TrackNotificationUpdateTimeSpan = 9,
            });

            Assert.Equal("7", viewModel.TrackMinDistanceText);
            Assert.Equal("8", viewModel.TrackMinTimeSpanText);
            Assert.Equal("9", viewModel.TrackNotificationUpdateTimeSpanText);
            Assert.False(viewModel.HasError);
        }

        [Fact]
        public void Validate_DefaultValues_ReturnsTrueWithoutWritingSettings()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            SettingViewModel viewModel = CreateViewModel(settings);

            Assert.True(viewModel.Validate());

            // 校验只暂存，落盘由 Apply 负责
            Assert.Equal(2, settings.TrackMinDistance);
            Assert.Equal(2, settings.TrackMinTimeSpan);
            Assert.Equal(10, settings.TrackNotificationUpdateTimeSpan);
            Assert.Equal(0, settings.SaveCount);
        }

        [Theory]
        [InlineData("0")]
        [InlineData("1")]
        [InlineData(" 5 ")]
        public void Validate_DistanceAtOrAboveZero_Passes(string text)
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackMinDistanceText = text;

            Assert.True(viewModel.Validate());
            Assert.False(viewModel.HasTrackMinDistanceError);
        }

        [Fact]
        public void Validate_NegativeDistance_FlagsOnlyDistance()
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackMinDistanceText = "-1";

            Assert.False(viewModel.Validate());
            Assert.True(viewModel.HasTrackMinDistanceError);
            Assert.False(viewModel.HasTrackMinTimeSpanError);
            Assert.False(viewModel.HasTrackNotificationUpdateTimeSpanError);
            Assert.True(viewModel.HasError);
            Assert.Contains("三个数值项", viewModel.ErrorMessage);
        }

        [Fact]
        public void Validate_NegativeTimeSpan_FlagsOnlyTimeSpan()
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackMinTimeSpanText = "-3";

            Assert.False(viewModel.Validate());
            Assert.False(viewModel.HasTrackMinDistanceError);
            Assert.True(viewModel.HasTrackMinTimeSpanError);
            Assert.False(viewModel.HasTrackNotificationUpdateTimeSpanError);
        }

        [Theory]
        [InlineData("0")]
        [InlineData("-1")]
        public void Validate_NotificationIntervalBelowOne_IsRejected(string text)
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackNotificationUpdateTimeSpanText = text;

            Assert.False(viewModel.Validate());
            Assert.True(viewModel.HasTrackNotificationUpdateTimeSpanError);
        }

        [Fact]
        public void Validate_NotificationIntervalOne_IsAccepted()
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackNotificationUpdateTimeSpanText = "1";

            Assert.True(viewModel.Validate());
        }

        [Theory]
        [InlineData("abc")]
        [InlineData("1.5")]
        [InlineData("")]
        [InlineData("   ")]
        public void Validate_NonNumericOrEmptyText_IsRejected(string text)
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackMinDistanceText = text;

            Assert.False(viewModel.Validate());
            Assert.True(viewModel.HasTrackMinDistanceError);
        }

        [Fact]
        public void Validate_AllThreeInvalid_FlagsAllRows()
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackMinDistanceText = "x";
            viewModel.TrackMinTimeSpanText = "";
            viewModel.TrackNotificationUpdateTimeSpanText = "0";

            Assert.False(viewModel.Validate());
            Assert.True(viewModel.HasTrackMinDistanceError);
            Assert.True(viewModel.HasTrackMinTimeSpanError);
            Assert.True(viewModel.HasTrackNotificationUpdateTimeSpanError);
        }

        [Fact]
        public void ChangedText_ClearsRowErrorImmediately()
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackMinDistanceText = "bad";
            Assert.False(viewModel.Validate());
            Assert.True(viewModel.HasTrackMinDistanceError);

            viewModel.TrackMinDistanceText = "3";

            Assert.False(viewModel.HasTrackMinDistanceError);
        }

        [Fact]
        public void ValidateAfterFailure_WithFixedTexts_ClearsErrorMessage()
        {
            SettingViewModel viewModel = CreateViewModel();
            viewModel.TrackMinDistanceText = "bad";
            Assert.False(viewModel.Validate());
            Assert.True(viewModel.HasError);

            viewModel.TrackMinDistanceText = "3";

            Assert.True(viewModel.Validate());
            Assert.False(viewModel.HasError);
            Assert.Null(viewModel.ErrorMessage);
        }

        [Fact]
        public void Apply_ValidValues_WritesAllThreeAndSaves()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            SettingViewModel viewModel = CreateViewModel(settings);
            viewModel.TrackMinDistanceText = "5";
            viewModel.TrackMinTimeSpanText = "6";
            viewModel.TrackNotificationUpdateTimeSpanText = "7";

            Assert.True(viewModel.Apply());

            Assert.Equal(5, settings.TrackMinDistance);
            Assert.Equal(6, settings.TrackMinTimeSpan);
            Assert.Equal(7, settings.TrackNotificationUpdateTimeSpan);
            Assert.Equal(1, settings.SaveCount);
        }

        [Fact]
        public void Apply_InvalidValues_ReturnsFalseAndWritesNothing()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            SettingViewModel viewModel = CreateViewModel(settings);
            viewModel.TrackMinDistanceText = "-5";

            Assert.False(viewModel.Apply());

            Assert.Equal(2, settings.TrackMinDistance);
            Assert.Equal(2, settings.TrackMinTimeSpan);
            Assert.Equal(10, settings.TrackNotificationUpdateTimeSpan);
            Assert.Equal(0, settings.SaveCount);
        }

        [Fact]
        public void RestoreSwitches_PutsBackValuesCapturedAtConstruction()
        {
            FakeMobileSettings settings = new FakeMobileSettings
            {
                CanRotate = true,
                ScreenAlwaysOn = true,
                AutoQuit = false,
                UseReticleInDraw = true,
                UseReticleInMeasure = false,
            };
            SettingViewModel viewModel = CreateViewModel(settings);

            settings.CanRotate = false;
            settings.ScreenAlwaysOn = false;
            settings.AutoQuit = true;
            settings.UseReticleInDraw = false;
            settings.UseReticleInMeasure = true;

            viewModel.RestoreSwitches();

            Assert.True(settings.CanRotate);
            Assert.True(settings.ScreenAlwaysOn);
            Assert.False(settings.AutoQuit);
            Assert.True(settings.UseReticleInDraw);
            Assert.False(settings.UseReticleInMeasure);
        }

        [Fact]
        public void RestoreSwitches_DoesNotTouchNumericSettings()
        {
            FakeMobileSettings settings = new FakeMobileSettings();
            SettingViewModel viewModel = CreateViewModel(settings);
            settings.TrackMinDistance = 42;

            viewModel.RestoreSwitches();

            Assert.Equal(42, settings.TrackMinDistance);
            Assert.Equal(0, settings.SaveCount);
        }

        [Fact]
        public void Constructor_NullSettings_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => new SettingViewModel(null));
        }
    }
}
