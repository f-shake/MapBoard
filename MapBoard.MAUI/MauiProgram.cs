using CommunityToolkit.Maui;
using Esri.ArcGISRuntime.Maui;
using Esri.ArcGISRuntime.Toolkit.Maui;
using FubarDev.FtpServer;
using FubarDev.FtpServer.FileSystem.DotNet;
using MapBoard.Diagnostics;
using MapBoard.Presentation.Services;
using MapBoard.Services;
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
                .ConfigureLifecycleEvents(events =>
                {
#if ANDROID
                    events.AddAndroid(android => android.OnCreate((activity, bundle) => MakeStatusBarTranslucent(activity)));

                    static void MakeStatusBarTranslucent(Android.App.Activity activity)
                    {
                        activity.Window.SetFlags(Android.Views.WindowManagerFlags.LayoutNoLimits, Android.Views.WindowManagerFlags.LayoutNoLimits);

                        activity.Window.ClearFlags(Android.Views.WindowManagerFlags.TranslucentStatus);

                        activity.Window.SetStatusBarColor(Android.Graphics.Color.Transparent);
                    }
#endif
                })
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

            builder.Services.AddSingleton<IPopupMenuService, MauiPopupMenuService>();
#if DEBUG
            builder.Logging.AddDebug();
#endif
            RegisterTileImageConverter();
            return builder.Build();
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
