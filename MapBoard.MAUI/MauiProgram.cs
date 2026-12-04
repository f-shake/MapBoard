using CommunityToolkit.Maui;
using Esri.ArcGISRuntime.Maui;
using Esri.ArcGISRuntime.Toolkit.Maui;
using MapBoard.Diagnostics;
using MapBoard.IO;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services;
using MapBoard.Services.Menus;
using MapBoard.Views;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Logging;
using Microsoft.Maui.LifecycleEvents;
using System.Diagnostics;
using System.Net;
using UraniumUI;

namespace MapBoard
{
    public static class MauiProgram
    {
        public static MauiApp CreateMauiApp()
        {
            // 和 App 构造函数里的赋值重复；保留是为了覆盖 CreateMauiApp 阶段（目前 Attach 只写 logcat，属防御性设置）
            Parameters.AppType = AppType.MAUI;

            // 必须最早挂：App/MainPage 构造期的 XAML 绑定失败也要算进启动窗口
            BindingFailureCollector.Attach();

            var builder = MauiApp.CreateBuilder()
                .UseMauiApp<App>()
                .UseUraniumUI()
                .UseUraniumUIMaterial()
                .ConfigureFonts(fonts =>
                {
                    fonts.AddFont("OpenSans-Regular.ttf", "OpenSansRegular");
                    fonts.AddFont("OpenSans-Semibold.ttf", "OpenSansSemibold");
                })
                // 只调一次：B10 之前这里和上面各调了一次，重复注册的行为没有文档保证
                .UseMauiCommunityToolkit(options =>
                {
                    options.SetShouldSuppressExceptionsInConverters(false);
                    options.SetShouldSuppressExceptionsInBehaviors(false);
                    options.SetShouldSuppressExceptionsInAnimations(false);
                })
                .UseArcGISRuntime()
                .UseArcGISToolkit();

            RegisterServices(builder.Services);

            // 菜单已经在 B10.1 换成 Android 原生控件，不再需要 DI 里的 IPopupMenuService
#if DEBUG
            builder.Logging.AddDebug();
#endif
            RegisterTileImageConverter();

#if ANDROID
            // MAUI 的 Switch 在“初始就绑定为开”时不会进入 On 视觉状态，把手会沿用关态颜色。
            // 这里按 IsToggled 直接设置开态深绿把手；关态清掉本地值，交回样式（Gray400/Gray500）。
            Microsoft.Maui.Handlers.SwitchHandler.Mapper.AppendToMapping("SwitchThumbColor", (handler, view) =>
            {
                if (view is Microsoft.Maui.Controls.Switch sw)
                {
                    sw.Loaded -= OnSwitchLoadedForThumb;
                    sw.Loaded += OnSwitchLoadedForThumb;
                    sw.Toggled -= OnSwitchToggledForThumb;
                    sw.Toggled += OnSwitchToggledForThumb;
                    ApplySwitchThumbColor(sw);
                }
            });
#endif
            return builder.Build();
        }

#if ANDROID
        private static void OnSwitchLoadedForThumb(object sender, EventArgs e)
        {
            if (sender is Microsoft.Maui.Controls.Switch sw)
            {
                ApplySwitchThumbColor(sw);
            }
        }

        private static void OnSwitchToggledForThumb(object sender, ToggledEventArgs e)
        {
            if (sender is Microsoft.Maui.Controls.Switch sw)
            {
                ApplySwitchThumbColor(sw);
            }
        }

        private static void ApplySwitchThumbColor(Microsoft.Maui.Controls.Switch sw)
        {
            if (sw.IsToggled)
            {
                sw.ThumbColor = Color.FromArgb("#14532D");
            }
            else
            {
                sw.ClearValue(Microsoft.Maui.Controls.Switch.ThumbColorProperty);
            }
        }
#endif

        /// <summary>
        /// 组合根：服务与 ViewModel 全部按单例/瞬态注册，页面与视图只通过构造注入或父视图赋值拿依赖。
        /// </summary>
        private static void RegisterServices(IServiceCollection services)
        {
            // B11.1：路径集合由组合根创建一次。原来 Core 的静态 FolderPaths 在“第一次碰到类型”时
            // 就建目录，现在最早在这里建好，之后 MobileConfig/日志/轨迹/地图包都用同一实例。
            MobileStoragePaths storagePaths = MobileStoragePaths.CreateForCurrentPlatform();
            storagePaths.EnsureDirectories();
            MauiLog.Configure(storagePaths.LogsPath);

            // 设置：同一个 MobileConfig 实例既是配置对象也是共享契约的实现
            MobileConfig config = MobileConfig.Load(storagePaths.ConfigPath);
            services.AddSingleton(config);
            services.AddSingleton<IMobileSettingsService>(config);

            services.AddSingleton<IFolderPaths>(storagePaths);
            services.AddSingleton<IMobileStoragePaths>(storagePaths);
            services.AddSingleton<IMapViewAccessor, MapViewAccessor>();
            services.AddSingleton<ISafeAreaService, SafeAreaService>();

            services.AddSingleton<IDialogService, DialogService>();
            services.AddSingleton<INotificationService, NotificationService>();
            services.AddSingleton<NativeBusyIndicator>();
            services.AddSingleton<LoadingService>();
            services.AddSingleton<ILoadingService>(p => p.GetRequiredService<LoadingService>());
            services.AddSingleton<INavigator, Navigator>();

            services.AddSingleton<MobileShellService>();
            services.AddSingleton<IMobileShell>(p => p.GetRequiredService<MobileShellService>());

            services.AddSingleton<MobileMapService>();
            services.AddSingleton<IMobileMapService>(p => p.GetRequiredService<MobileMapService>());

            services.AddSingleton<TrackServiceAdapter>();
            services.AddSingleton<ITrackService>(p => p.GetRequiredService<TrackServiceAdapter>());

            // 原生菜单：视图注入 IMenuService，锚定控件仍由视图传入
            services.AddSingleton<NativeMenuService>();
            services.AddSingleton<IMenuService>(p => p.GetRequiredService<NativeMenuService>());

            // 页面与页面级 ViewModel
            services.AddSingleton<MainPage>();
            services.AddSingleton<MainPageViewModel>();
            services.AddSingleton<BaseLayerViewModel>();
            services.AddSingleton<FtpViewModel>();
            services.AddSingleton<ImportViewModel>();
            services.AddSingleton<LayerViewModel>();
            services.AddSingleton<TrackingBarViewModel>();
            services.AddSingleton<TrackViewModel>();
        }

        /// <summary>
        /// 注册非通用格式瓦片转 PNG 的安卓实现，供 Core 的 XYZTiledLayer 调用
        /// </summary>
        private static void RegisterTileImageConverter()
        {
#if ANDROID
            MapBoard.Mapping.TileImageConverter.ConvertToPngAsync = bytes => Task.Run(() =>
            {
                using var bitmap = Android.Graphics.BitmapFactory.DecodeByteArray(bytes, 0, bytes.Length);
                if (bitmap == null)
                {
                    return null;
                }
                using var stream = new System.IO.MemoryStream();
                if (!bitmap.Compress(Android.Graphics.Bitmap.CompressFormat.Png, 100, stream))
                {
                    return null;
                }
                return stream.ToArray();
            });
#endif
        }
    }
}
