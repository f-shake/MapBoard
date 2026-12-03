using MapBoard.Presentation.Services;
using System;
using System.Globalization;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 设置页：显示与交互开关直接绑 <see cref="Settings"/>，轨迹记录的三个数值项在这里校验并落盘。
    /// </summary>
    /// <remarks>
    /// 原实现由视图直接绑移动端配置单例、在 code-behind 里读 Entry 文本再写回，静态访问从这里消失。
    /// 改成构造注入 <see cref="IMobileSettingsService"/> 后，静态单例访问从视图消失，校验也能单测。
    /// 取消时把开关恢复成打开前的值：配置对象是共享单例，不恢复的话“取消”会被后台兜底保存变成“保存”。
    /// </remarks>
    public sealed class SettingViewModel : MobileViewModelBase
    {
        private readonly (bool CanRotate, bool ScreenAlwaysOn, bool AutoQuit, bool UseReticleInDraw, bool UseReticleInMeasure) originalSwitches;

        private bool hasTrackMinDistanceError;

        private bool hasTrackMinTimeSpanError;

        private bool hasTrackNotificationUpdateTimeSpanError;

        private int pendingTrackMinDistance;

        private int pendingTrackMinTimeSpan;

        private int pendingTrackNotificationUpdateTimeSpan;

        private string trackMinDistanceText;

        private string trackMinTimeSpanText;

        private string trackNotificationUpdateTimeSpanText;

        public SettingViewModel(IMobileSettingsService settings)
        {
            Settings = settings ?? throw new ArgumentNullException(nameof(settings));

            // init 属性允许在构造函数里赋值，所以 Settings 仍是构造注入，不需要对象初始化器。
            originalSwitches = (settings.CanRotate, settings.ScreenAlwaysOn, settings.AutoQuit, settings.UseReticleInDraw, settings.UseReticleInMeasure);
            TrackMinDistanceText = settings.TrackMinDistance.ToString(CultureInfo.InvariantCulture);
            TrackMinTimeSpanText = settings.TrackMinTimeSpan.ToString(CultureInfo.InvariantCulture);
            TrackNotificationUpdateTimeSpanText = settings.TrackNotificationUpdateTimeSpan.ToString(CultureInfo.InvariantCulture);
        }

        /// <summary>
        /// 最短记录距离（米）的输入框文本。
        /// </summary>
        public string TrackMinDistanceText
        {
            get => trackMinDistanceText;
            set
            {
                if (SetProperty(ref trackMinDistanceText, value))
                {
                    HasTrackMinDistanceError = false;
                }
            }
        }

        /// <summary>
        /// 最短记录时间间隔（秒）的输入框文本。
        /// </summary>
        public string TrackMinTimeSpanText
        {
            get => trackMinTimeSpanText;
            set
            {
                if (SetProperty(ref trackMinTimeSpanText, value))
                {
                    HasTrackMinTimeSpanError = false;
                }
            }
        }

        /// <summary>
        /// 通知更新时间间隔（秒）的输入框文本。
        /// </summary>
        public string TrackNotificationUpdateTimeSpanText
        {
            get => trackNotificationUpdateTimeSpanText;
            set
            {
                if (SetProperty(ref trackNotificationUpdateTimeSpanText, value))
                {
                    HasTrackNotificationUpdateTimeSpanError = false;
                }
            }
        }

        /// <summary>
        /// 最短记录距离是否非法（行内红字）。
        /// </summary>
        public bool HasTrackMinDistanceError
        {
            get => hasTrackMinDistanceError;
            private set => SetProperty(ref hasTrackMinDistanceError, value);
        }

        /// <summary>
        /// 最短记录时间间隔是否非法（行内红字）。
        /// </summary>
        public bool HasTrackMinTimeSpanError
        {
            get => hasTrackMinTimeSpanError;
            private set => SetProperty(ref hasTrackMinTimeSpanError, value);
        }

        /// <summary>
        /// 通知更新时间间隔是否非法（行内红字）。
        /// </summary>
        public bool HasTrackNotificationUpdateTimeSpanError
        {
            get => hasTrackNotificationUpdateTimeSpanError;
            private set => SetProperty(ref hasTrackNotificationUpdateTimeSpanError, value);
        }

        /// <summary>
        /// 校验三个数值项。返回 false 时原因已写入 <see cref="MobileViewModelBase.ErrorMessage"/>，
        /// 同时把非法项的行内红字打开。
        /// </summary>
        public override bool Validate()
        {
            ClearError();

            bool distanceValid = TryParseInt(TrackMinDistanceText, 0, out int minDistance);
            bool timeSpanValid = TryParseInt(TrackMinTimeSpanText, 0, out int minTimeSpan);
            bool notificationValid = TryParseInt(TrackNotificationUpdateTimeSpanText, 1, out int notificationTimeSpan);

            HasTrackMinDistanceError = !distanceValid;
            HasTrackMinTimeSpanError = !timeSpanValid;
            HasTrackNotificationUpdateTimeSpanError = !notificationValid;

            if (!distanceValid || !timeSpanValid || !notificationValid)
            {
                SetError("轨迹记录的三个数值项不合法，请按行内提示修改");
                return false;
            }

            // 校验通过才写回，避免半套值落盘；实际保存时机由 Apply 负责。
            pendingTrackMinDistance = minDistance;
            pendingTrackMinTimeSpan = minTimeSpan;
            pendingTrackNotificationUpdateTimeSpan = notificationTimeSpan;
            return true;
        }

        /// <summary>
        /// 校验通过后写入配置并立即落盘。视图点“应用”时调用。
        /// </summary>
        /// <returns>false 表示校验未通过，对话框应保持打开。</returns>
        public bool Apply()
        {
            if (!Validate())
            {
                return false;
            }

            Settings.TrackMinDistance = pendingTrackMinDistance;
            Settings.TrackMinTimeSpan = pendingTrackMinTimeSpan;
            Settings.TrackNotificationUpdateTimeSpan = pendingTrackNotificationUpdateTimeSpan;
            Settings.Save();
            return true;
        }

        /// <summary>
        /// 把开关恢复成打开设置页之前的值（取消时调用）。
        /// </summary>
        public void RestoreSwitches()
        {
            Settings.CanRotate = originalSwitches.CanRotate;
            Settings.ScreenAlwaysOn = originalSwitches.ScreenAlwaysOn;
            Settings.AutoQuit = originalSwitches.AutoQuit;
            Settings.UseReticleInDraw = originalSwitches.UseReticleInDraw;
            Settings.UseReticleInMeasure = originalSwitches.UseReticleInMeasure;
        }

        private static bool TryParseInt(string text, int minValue, out int value)
        {
            return int.TryParse(text?.Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out value)
                && value >= minValue;
        }
    }
}
