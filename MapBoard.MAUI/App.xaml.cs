using CommunityToolkit.Maui.Alerts;
using Esri.ArcGISRuntime;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using MapBoard.Diagnostics;
using MapBoard.IO;
using MapBoard.Mapping;
using MapBoard.Presentation.Diagnostics;
using MapBoard.Presentation.Services;
using MapBoard.Services;
using MapBoard.Views;
using Microsoft.Extensions.DependencyInjection;
using System.Linq;

namespace MapBoard
{
    public partial class App : Application
    {
        private readonly IMapViewAccessor mapViewAccessor;

        private readonly IMobileSettingsService settings;

        private readonly IFolderPaths folderPaths;

        /// <summary>
        /// 组合根：服务由 <see cref="MauiProgram"/> 注册，这里解析首页并持有退出保存要用的服务。
        /// </summary>
        public App(IServiceProvider services)
        {
            if (services == null)
            {
                throw new ArgumentNullException(nameof(services));
            }
            mapViewAccessor = services.GetRequiredService<IMapViewAccessor>();
            settings = services.GetRequiredService<IMobileSettingsService>();
            folderPaths = services.GetRequiredService<IFolderPaths>();

            Parameters.AppType = AppType.MAUI;
            ArcGISRuntimeEnvironment.EnableTimestampOffsetSupport = true;

            MauiExceptions.UnhandledException += MauiExceptions_UnhandledException;

            InitializeComponent();

            MainPage = services.GetRequiredService<MainPage>();
        }

        protected override void OnSleep()
        {
            base.OnSleep();
            // 退出前把这一轮采集到的绑定失败汇总落盘/logcat，真机验收脚本靠它断言
            BindingFailureCollector.Dump("sleep");
        }

        /// <summary>
        /// 保存配置、地图视点与图层。退出、切后台、Activity 销毁前都会调用。
        /// </summary>
        public void SaveConfigsAndStatus()
        {
            settings.Save();
            MapBoard.Mapping.MainMapView map = mapViewAccessor?.Active;
            if (map == null)
            {
                return;
            }
            if (map.IsLoaded && map.Layers != null)
            {
                // 地图“已加载”不等于已经有有效视点：空白工程或视点尚未算出来时，
                // GetCurrentViewpoint 会抛 ArcGISRuntimeException “Bounding geometry is empty”，
                // 线上因此崩过一次（在 OnPause 里，用户看到的是直接闪退）。
                try
                {
                    if (map.GetCurrentViewpoint(ViewpointType.BoundingGeometry)?.TargetGeometry is Envelope envelope)
                    {
                        var json = envelope.ToJson();
                        if (map.Layers.MapViewExtentJson != json)
                        {
                            map.Layers.MapViewExtentJson = json;
                        }
                    }
                }
                catch (ArcGISRuntimeException ex)
                {
                    System.Diagnostics.Debug.WriteLine($"保存视点失败，已跳过：{ex.Message}");
                }
            }
            try
            {
                map.Layers.Save();
            }
            catch (Exception ex)
            {
                System.Diagnostics.Debug.WriteLine($"保存图层失败：{ex}");
            }
        }

        protected override void OnStart()
        {
            base.OnStart();
            Resources["DateTimeFormat"] = "{0:" + Parameters.TimeFormat + "}";
            Resources["DateFormat"] = "{0:" + Parameters.DateFormat + "}";
        }
        private readonly CrashLogThrottle crashThrottle = new(TimeSpan.FromSeconds(60));

        private void MauiExceptions_UnhandledException(object sender, UnhandledExceptionEventArgs e)
        {
            string strEx = e.ExceptionObject.ToString();
            if (strEx.Contains("System.Net.Sockets")
                || strEx.Contains("Http2Connection")
                || strEx.Contains("Esri.ArcGISRuntime.Http.Caching.CacheManager"))
            {
                //FTP服务存在问题，打开后关闭应用，再次打开就会报错
                return;
            }

            // 线上那份日志里，一次“继续记录轨迹”的崩溃在几十分钟内写出了 338 个文件，
            // 真正有信息量的首条反而被淹没。同一签名 60 秒内只留一份。
            var signature = BuildCrashSignature(e.ExceptionObject as Exception);
            //写之前先取一下上一轮被压掉的次数，落盘时一并记上，否则崩溃风暴过后只剩首条、看不出后来又崩了几次
            var suppressedBefore = crashThrottle.SuppressedCount(signature);
            if (!crashThrottle.ShouldWrite(signature))
            {
                return;
            }

            var message = (e.ExceptionObject as Exception).ToString();
            if (suppressedBefore > 0)
            {
                message += $"{Environment.NewLine}{Environment.NewLine}（上一条同类崩溃在被抑制期间又出现了 {suppressedBefore} 次）";
            }

            File.WriteAllText(Path.Combine(folderPaths.LogsPath, $"Crash_{DateTime.Now:yyyyMMdd_HHmmss}.log"),
                message);
            //Toast.Make((e.ExceptionObject as Exception).ToString());
        }

        private static string BuildCrashSignature(Exception ex)
        {
            if (ex == null)
            {
                return "unknown";
            }

            var frame = ex.StackTrace?
                .Split('\n')
                .Select(p => p.Trim())
                .FirstOrDefault(p => p.Contains("at MapBoard."));
            return frame == null ? ex.GetType().FullName : $"{ex.GetType().FullName} @ {frame}";
        }
    }
}
