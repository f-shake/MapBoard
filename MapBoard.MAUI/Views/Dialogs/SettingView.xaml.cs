using System.Diagnostics;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services;
using MapBoard.Views.Hosting;
using Microsoft.Extensions.DependencyInjection;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 设置页正文。标题栏、底部按钮与保存时机由 <see cref="NativeDialogHost"/> 统一负责。
/// </summary>
/// <remarks>
/// 开关双向绑定到 <see cref="SettingViewModel.Settings"/>（安卓设置服务），三个数值项由 VM 校验并落盘；
/// 校验、写回与“取消时恢复开关”都在 VM 里，这里只剩宿主调用与“关于”链接的打开动作。
/// </remarks>
public partial class SettingView : ContentView
{
    private const string AboutUrl = "https://github.com/f-shake/MapBoard";

    private readonly SettingViewModel viewModel;

    public SettingView(SettingViewModel viewModel)
    {
        this.viewModel = viewModel ?? throw new ArgumentNullException(nameof(viewModel));

        InitializeComponent();
        BindingContext = viewModel;
    }

    /// <summary>
    /// 以原生对话框显示设置页。
    /// </summary>
    /// <returns>true 表示点了“应用”且校验通过、配置已保存；false 表示取消或校验未通过。</returns>
    public static async Task<bool> ShowAsync()
    {
        IServiceProvider services = CompositionRoot.Container;
        var view = new SettingView(new SettingViewModel(services.GetRequiredService<IMobileSettingsService>()));

        bool applied = await NativeDialogHost.ShowAsync(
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
            view.viewModel.RestoreSwitches();
        }

        return applied;
    }

    private Task<bool> ApplyAsync()
    {
        return Task.FromResult(viewModel.Apply());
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
