using Android.App;
using Android.Content;
using Android.Content.PM;
using Android.Content.Res;
using Android.OS;
using Android.Views;
using Android.Widget;
using MapBoard.Model;
using MapBoard.Platforms.Android;
using MapBoard.Presentation.Services;
using MapBoard.Services;
using MapBoard.Services.Menus;
using MapBoard.Views.Hosting;
using Microsoft.Extensions.DependencyInjection;
using Debug = System.Diagnostics.Debug;
using MauiApp = Microsoft.Maui.Controls.Application;

namespace MapBoard
{
    [Activity(Theme = "@style/MyAppTheme", MainLauncher = true, LaunchMode = LaunchMode.SingleTask, ConfigurationChanges = ConfigChanges.ScreenSize | ConfigChanges.Orientation | ConfigChanges.UiMode | ConfigChanges.ScreenLayout | ConfigChanges.SmallestScreenSize | ConfigChanges.Density)]
    public class MainActivity : MauiAppCompatActivity
    {
        private bool hasPressedBack = false;
        private bool isActive = false;
        private int stopID = 0;
        AndroidServiceConnection trackServiceConnection = new AndroidServiceConnection();

        /// <summary>
        /// Activity 由系统创建，拿不到构造注入，只能从 MAUI 的组合根取服务。
        /// </summary>
        private static IServiceProvider Services => CompositionRoot.Container;

        private IMapViewAccessor MapAccessor => Services.GetRequiredService<IMapViewAccessor>();

        private ITrackService Track => Services?.GetRequiredService<ITrackService>();

        private IMobileShell Shell => Services?.GetRequiredService<IMobileShell>();

        public override async void OnBackPressed()
        {
            MapBoard.Mapping.MainMapView mapView = MapAccessor?.Active;
            if (mapView?.CurrentStatus == MapViewStatus.Draw)
            {
                mapView.Editor.Cancel();
            }
            else if (mapView?.CurrentStatus == MapViewStatus.Select)
            {
                mapView.ClearSelection();
            }
            else if (Shell?.IsAnyTransientPanelOpen() == true)
            {
                Shell.CloseAllPanels();
            }
            else
            {
                if (hasPressedBack)
                {
                    ExitApp();
                }

                else
                {
                    hasPressedBack = true;
                    Toast.MakeText(this, "再按一次退出应用", ToastLength.Short).Show();
                    await Task.Delay(2000);
                    hasPressedBack = false;
                }
            }
        }

        /// <summary>
        /// 退出应用。
        /// </summary>
        /// <remarks>
        /// 只 <c>Finish()</c> 会留下“进程还活着、Activity 没了”的状态，之后再从桌面进来时
        /// MAUI 会抛 “window already associated with an active Activity”（线上一年 12 次）。
        /// 把任务栈与进程一起收掉，这个中间状态就不存在了。
        /// </remarks>
        public void ExitApp()
        {
            try
            {
                if (AndroidTrackService.IsRunning)
                {
                    UnbindService(trackServiceConnection);
                    StopService(new Intent(this, typeof(AndroidTrackService)));
                }
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"停止轨迹服务失败：{ex}");
            }

            //先同步保存一次（config、layers.json、地图视点），再给生命周期回调留一点时间跑完
            //（OnPause 里的保存、AndroidTrackService.OnDestroy 里轨迹最后一段落盘），最后才杀进程
            (MauiApp.Current as App)?.SaveConfigsAndStatus();
            FinishAndRemoveTask();
            _ = Task.Run(async () =>
            {
                await Task.Delay(500);
                Process.KillProcess(Process.MyPid());
            });
        }


        /// <summary>
        /// 状态栏/导航条图标的明暗跟随主题。
        /// </summary>
        public void ApplySystemBarAppearance()
        {
            var controller = AndroidX.Core.View.WindowCompat.GetInsetsController(Window, Window.DecorView);
            if (controller == null)
            {
                return;
            }

            // Android 15+ 官方说 statusBarColor 已废弃，但实测（小米 14 / Android 16）它仍然生效：
            // 不设的话状态栏会画一层黑底，把已经铺到栏后的地图挡住。旧版就是靠这一行做到的。
            Window.SetStatusBarColor(Android.Graphics.Color.Transparent);
            Window.SetNavigationBarColor(Android.Graphics.Color.Transparent);
            var light = MauiApp.Current?.RequestedTheme == AppTheme.Light;
            controller.AppearanceLightStatusBars = light;
            controller.AppearanceLightNavigationBars = light;
        }
        public void StartTrackService()
        {
            if (AndroidTrackService.IsRunning)
            {
                throw new Exception("服务已经在运行");
            }
            Intent intent = new Intent(this, typeof(AndroidTrackService));
            StartForegroundService(intent);
            BindService(new Intent(this, typeof(AndroidTrackService)), trackServiceConnection, 0);
        }

        public void StopTrackService()
        {
            UnbindService(trackServiceConnection);
            StopService(new Intent(this, typeof(AndroidTrackService)));
        }

        protected override void OnCreate(Bundle savedInstanceState)
        {
            base.OnCreate(savedInstanceState);

            // edge-to-edge 与安全区：必须在内容视图建好后装监听，所以放在 base 之后
            ISafeAreaService safeArea = Services?.GetRequiredService<ISafeAreaService>();
            if (safeArea != null)
            {
                Platforms.Android.SafeAreaService.Attach(this, safeArea);
            }
            ApplySystemBarAppearance();

            // 页面与各 Layout 在 XAML 里显式写了 SafeAreaEdges="None"，所以页面从屏幕顶端开始；
            // 给面板/底栏补留白的事由 ISafeAreaService 的订阅者负责（只补一次）。

            if (AndroidTrackService.IsRunning)
            {
                BindService(new Intent(this, typeof(AndroidTrackService)), trackServiceConnection, 0);
            }
        }

        protected async override void OnDestroy()
        {
            Debug.WriteLine("MainActivity Destroy");
            base.OnDestroy();
            NativeDialogHost.DismissAll();
            //Activity 重建时把还挂着的原生进度框与菜单一并收掉，避免 WindowLeaked 与“只改文案不显示”的假死
            (Services?.GetRequiredService<ILoadingService>() as LoadingService)?.Reset();
            Services?.GetRequiredService<IMenuService>().DismissAll();
            if (AndroidTrackService.IsRunning)
            {
                UnbindService(trackServiceConnection);
            }

            var dataSource = MapAccessor?.Active?.LocationDisplay?.DataSource;
            if (dataSource != null)
            {
                await dataSource.StopAsync();
            }
        }

        protected override void OnPostResume()
        {
            base.OnPostResume();
            // 每次回到前台再兜一次底：框架可能在 insets 变化后把内边距加回去
        }
        protected override void OnPause()
        {
            Debug.WriteLine("MainActivity Pause");
            base.OnPause();
            (MauiApp.Current as App)?.SaveConfigsAndStatus();
        }

        protected override void OnResume()
        {
            Debug.WriteLine("MainActivity Resume");
            base.OnResume();

            //Activity 声明了 ConfigChanges.UiMode，深浅色切换不会重建 Activity，
            //系统栏图标的明暗必须在这里重新刷一次，否则会停在启动时的那套
            ApplySystemBarAppearance();
        }

        public override void OnConfigurationChanged(Configuration newConfig)
        {
            base.OnConfigurationChanged(newConfig);
            ApplySystemBarAppearance();
        }

        protected override async void OnStart()
        {
            isActive = true;
            Debug.WriteLine("MainActivity Start");
            base.OnStart();
            var mapView = MapAccessor?.Active;
            if (mapView?.LocationDisplay != null
                && mapView.LocationDisplay.DataSource.Status == Esri.ArcGISRuntime.Location.LocationDataSourceStatus.Stopped
                && mapView.LocationDisplay.DataSource is LocationDataSourceAndroidImpl) //表示不是第一次打开了。第一次打开需要初始化。
            {
                await mapView.LocationDisplay.DataSource.StartAsync();
            }
        }

        protected override async void OnStop()
        {
            isActive = false;
            Debug.WriteLine("MainActivity Stop");
            base.OnStop();
            if (Track?.IsRunning != true)
            {
                //如果开着轨迹记录，那么就不用停止LocationDisplay了，防止重新进去的时候又要重新定位
                var dataSource = MapAccessor?.Active?.LocationDisplay?.DataSource;
                if (dataSource != null)
                {
                    await dataSource.StopAsync();
                }
            }

            int currentStopID = ++stopID;
            await Task.Delay(1000 * 60 * 1);
            IMobileSettingsService settings = Services?.GetRequiredService<IMobileSettingsService>();
            if (settings?.AutoQuit == true //开启自动退出
                && !isActive //Activity在后台
                && currentStopID == stopID //当前方法启动时和当前运行行之间，没有发生再一次的OnStop
                && AndroidTrackService.IsRunning == false) //没有在记录轨迹
            {
                ExitApp();
            }
        }
    }
}
