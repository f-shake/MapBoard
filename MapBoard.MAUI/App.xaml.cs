using CommunityToolkit.Maui.Alerts;
using Esri.ArcGISRuntime;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using MapBoard.Diagnostics;
using MapBoard.IO;
using MapBoard.Mapping;
using MapBoard.Presentation.Diagnostics;
using MapBoard.Views;
using System.Linq;

namespace MapBoard
{
    public partial class App : Application
    {
        public App()
        {
            Parameters.AppType = AppType.MAUI;
            ArcGISRuntimeEnvironment.EnableTimestampOffsetSupport = true;

            MauiExceptions.UnhandledException += MauiExceptions_UnhandledException;

            InitializeComponent();

            MainPage = new MainPage();
        }

        /// <summary>
        /// 应用级服务容器。B10.1 起菜单与对话框都改成原生控件（不再经容器解析），
        /// 这里留给 B11 迁 ViewModel 时扩展。
        /// </summary>
        public static IServiceProvider Services => IPlatformApplication.Current?.Services;

        protected override void OnSleep()
        {
            base.OnSleep();
            // 退出前把这一轮采集到的绑定失败汇总落盘/logcat，真机验收脚本靠它断言
            BindingFailureCollector.Dump("sleep");
        }

        public static void SaveConfigsAndStatus()
        {
            MobileConfig.Instance.Save();
            var map = MainMapView.Current;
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
            catch(Exception ex)
            {
   //             System.ArgumentNullException: ArgumentNull_Generic Arg_ParamName_Name, o
   //at Newtonsoft.Json.Linq.JToken.FromObjectInternal(Object o, JsonSerializer jsonSerializer)
   //at Newtonsoft.Json.Linq.JArray.FromObject(Object o, JsonSerializer jsonSerializer)
   //at Newtonsoft.Json.Linq.JArray.FromObject(Object o)
   //at MapBoard.Model.LayerCollection.Save(String path)
   //at MapBoard.Mapping.Model.MapLayerCollection.Save()
   //at MapBoard.App.SaveConfigsAndStatus()
   //at MapBoard.MainActivity.OnPause()
   //at Android.App.Activity.n_OnPause(IntPtr jnienv, IntPtr native__this)
   //at Android.Runtime.JNINativeWrapper.Wrap_JniMarshal_PP_V(_JniMarshal_PP_V callback, IntPtr jnienv, IntPtr klazz)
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

            File.WriteAllText(Path.Combine(FolderPaths.LogsPath, $"Crash_{DateTime.Now:yyyyMMdd_HHmmss}.log"),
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
