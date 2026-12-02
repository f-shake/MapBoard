using System.Diagnostics;
using System.Globalization;
using MapBoard.Views.Hosting;
using Microsoft.Maui.ApplicationModel;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 设置页正文。标题栏、底部按钮与保存时机由 <see cref="NativeDialogHost"/> 统一负责。
/// </summary>
/// <remarks>
/// 开关直接双向绑定到 <see cref="MapBoard.MobileConfig"/>，与旧设置弹窗一致；三个数值项在点“应用”时校验，
/// 非法输入在行内红字提示并阻止关闭，校验通过才写入配置并落盘。取消时把开关恢复成打开前的值，
/// 避免“取消”被后台兜底保存变成“保存”。
/// </remarks>
public partial class SettingView : ContentView
{
    private const string AboutUrl = "https://github.com/f-shake/MapBoard";

    private readonly (bool CanRotate, bool ScreenAlwaysOn, bool AutoQuit, bool UseReticleInDraw, bool UseReticleInMeasure) originalSwitches;

    public SettingView()
    {
        InitializeComponent();

        var config = MobileConfig.Instance;
        originalSwitches = (config.CanRotate, config.ScreenAlwaysOn, config.AutoQuit, config.UseReticleInDraw, config.UseReticleInMeasure);
        BindingContext = config;
    }

    /// <summary>
    /// 以原生对话框显示设置页。
    /// </summary>
    /// <returns>true 表示点了“应用”且校验通过、配置已保存；false 表示取消或校验未通过。</returns>
    public static async Task<bool> ShowAsync()
    {
        var view = new SettingView();
        var applied = await NativeDialogHost.ShowAsync(
            view,
            new DialogOptions
            {
                Title = "设置",
                PrimaryText = "应用",
                SecondaryText = "取消",
                MaxWidth = 720,
            },
            view.ApplyAsync);

        if (!applied)
        {
            view.RestoreSwitches();
        }

        return applied;
    }

    /// <summary>
    /// 校验三个数值项；全部合法时写入配置并保存。
    /// </summary>
    /// <returns>false 表示有一项不合法，对话框保持打开。</returns>
    private Task<bool> ApplyAsync()
    {
        var distanceValid = TryParseInt(TrackMinDistanceEntry, TrackMinDistanceError, 0, out var minDistance);
        var timeSpanValid = TryParseInt(TrackMinTimeSpanEntry, TrackMinTimeSpanError, 0, out var minTimeSpan);
        var notificationValid = TryParseInt(TrackNotificationUpdateTimeSpanEntry, TrackNotificationUpdateTimeSpanError, 1, out var notificationTimeSpan);
        if (!distanceValid || !timeSpanValid || !notificationValid)
        {
            return Task.FromResult(false);
        }

        var config = MobileConfig.Instance;
        config.TrackMinDistance = minDistance;
        config.TrackMinTimeSpan = minTimeSpan;
        config.TrackNotificationUpdateTimeSpan = notificationTimeSpan;
        config.Save();
        return Task.FromResult(true);
    }

    /// <summary>
    /// 把开关恢复成打开设置页之前的值（取消时调用）。
    /// </summary>
    private void RestoreSwitches()
    {
        var config = MobileConfig.Instance;
        config.CanRotate = originalSwitches.CanRotate;
        config.ScreenAlwaysOn = originalSwitches.ScreenAlwaysOn;
        config.AutoQuit = originalSwitches.AutoQuit;
        config.UseReticleInDraw = originalSwitches.UseReticleInDraw;
        config.UseReticleInMeasure = originalSwitches.UseReticleInMeasure;
    }

    private static bool TryParseInt(Entry entry, Label errorLabel, int minValue, out int value)
    {
        var text = entry.Text?.Trim();
        if (int.TryParse(text, NumberStyles.Integer, CultureInfo.InvariantCulture, out value) && value >= minValue)
        {
            errorLabel.IsVisible = false;
            return true;
        }

        errorLabel.IsVisible = true;
        return false;
    }

    private async void About_Tapped(object sender, TappedEventArgs e)
    {
        try
        {
            await Browser.Default.OpenAsync(new Uri(AboutUrl), BrowserLaunchMode.SystemPreferred);
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"打开关于链接失败：{ex}");
        }
    }
}
