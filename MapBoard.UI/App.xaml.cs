//#define PipeTest
using MapBoard.Wpf.Program;
using MapBoard.Wpf.Dialog;
using iNKORE.UI.WPF.Modern.Controls;
using MapBoard.Wpf;
using MapBoard.Wpf.CommonDialog;
using System;
using System.Globalization;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using log4net;
using Microsoft.Extensions.DependencyInjection;
using MapBoard.UI;
using MapBoard.UI.Services;
using System.Windows.Controls;
using System.Windows.Media.Imaging;
using iNKORE.UI.WPF.Modern.Controls.Primitives;
using System.Windows.Media;
using MapBoard.UI.GpxToolbox;
using log4net.Appender;
using MapBoard.Util;
using System.Xml;
using log4net.Layout;
using System.Reflection;
using System.Diagnostics;
using MapBoard.IO;
using MapBoard.IO.Formats.Gps;
using MapBoard.Mapping;
using Esri.ArcGISRuntime;
using MapBoard.Presentation.Services;

[assembly: log4net.Config.XmlConfigurator(ConfigFile = "log4net.config", Watch = true)]

namespace MapBoard
{
    /// <summary>
    /// App.xaml 的交互逻辑
    /// </summary>
    public partial class App : Application
    {
        /// <summary>
        /// 用于保证同时只运行一个进程的单例检测
        /// </summary>
        private SingleInstance singleInstance;

        /// <summary>
        /// 目录集合。组合根最早创建，注入给所有需要路径的服务与视图。
        /// </summary>
        private IFolderPaths folderPaths;

        /// <summary>
        /// 应用设置。组合根启动时加载一次，之后经 DI 以 ISettingsService 单例分发（B11.1 删除静态 Instance）。
        /// </summary>
        private Config config;

        /// <summary>
        /// 窗口工厂与 IPC 宿主（B11.1：取代静态窗口创建入口）。
        /// </summary>
        private WindowFactory windowFactory;

        private PipeHelper pipeHelper;

        public App()
        {
            AppContext.SetSwitch("Switch.System.Windows.Media.EnableHardwareAccelerationInRdp", true);
            Parameters.AppType = AppType.WPF;
            ArcGISRuntimeEnvironment.EnableTimestampOffsetSupport = true;

            try
            {
                SplashWindow.CreateAndShow();
            }
            catch (Exception ex)
            {
            }
        }

        /// <summary>
        /// 日志系统
        /// </summary>
        public static ILog Log { get; private set; }

        private void Application_Exit(object sender, ExitEventArgs e)
        {
            // 绑定诊断的汇总行要在退出前写完：collect-bindings.ps1 只认这一行取数
            MapBoard.UI.Diagnostics.BindingDiagnostics.Detach();
            Log.Info("程序正常关闭");
        }

        private async void Application_Startup(object sender, StartupEventArgs e)
        {
#if !DEBUG
            UnhandledException.RegistAll();
            UnhandledException.UnhandledExceptionCatched += UnhandledException_UnhandledExceptionCatched;
#endif
            // B11.1：目录集合改由组合根显式创建。原来 Core 的静态 FolderPaths 在“第一次碰到类型”时
            // 就建目录（D76 的同类副作用），现在最早在这一步建好，后面 InitializeLogs/瓦片缓存/绑定诊断都用它。
            folderPaths = new DesktopFolderPaths(FzLib.Application.ApplicationInfo.ProgramDirectoryPath);
            folderPaths.EnsureDirectories();
            InitializeLogs();
            ConfigureServices();


            //单例检测
            singleInstance = new SingleInstance(FzLib.Application.ApplicationInfo.ProgramName);
            //await singleInstance.CheckAndOpenWindow<MainWindow>(this);
            if (singleInstance.ExistAnotherInstance)
            {
                Log.Info("已存在正在运行的程序");
                if (e.Args.Length > 0)
                {
                    string arg = e.Args[0];

                    if (arg.EndsWith(".gpx"))
                    {
                        PipeHelper.LoadGpxs(e.Args);
                        //pipe.SendGpxAsync(e.Args);
                    }
                }
                Environment.Exit(0);
                return;
            }
            pipeHelper = new PipeHelper(windowFactory);
            pipeHelper.StartHost();


            // ApplicationInfo.ProgramDirectoryPath 带尾随分隔符（旧 FzLib.Program.App 不带），日志这里去掉，保持基线锚点文本不变
            string programDirectory = System.IO.Path.TrimEndingDirectorySeparator(FzLib.Application.ApplicationInfo.ProgramDirectoryPath);
            System.IO.Directory.SetCurrentDirectory(programDirectory);
            // 手测副本的判定依据：这两行指向副本目录才说明便携模式生效（E3）
            Log.Info($"程序目录：{programDirectory}，当前目录：{System.IO.Directory.GetCurrentDirectory()}");

            // 绑定错误诊断：仅在 MAPBOARD_BINDING_DIAG=1 时生效，供 collect-bindings.ps1 取基数
            MapBoard.UI.Diagnostics.BindingDiagnostics.Attach(folderPaths.LogsPath);

            // 分批让出必须排在 Background 优先级：默认的 Task.Yield 排在 Normal，续体会抢在输入/渲染前面，
            // 万级要素统计时窗口照旧不响应（B8 复核发现）
            MapBoard.Presentation.Threading.UiThreadBatcher.YieldAsync = async () =>
            {
                await System.Windows.Threading.Dispatcher.Yield(System.Windows.Threading.DispatcherPriority.Background);
            };

            //设置日期时间格式
            Model.FeatureAttribute.DateFormat = Parameters.DateFormat;
            Model.FeatureAttribute.DateTimeFormat = Parameters.TimeFormat;
            Parameters.GpxSpeedSmoothWindow = config.GpxSpeedSmoothWindow;
            Resources["DateTimeFormat"] = Parameters.TimeFormat;
            Resources["DateFormat"] = Parameters.DateFormat;

            //设置属性
            config.ThemeChanged += (p1, p2) =>
                Theme.SetTheme(config.Theme);
            WindowBase.WindowCreated += (p1, p2) =>
                Theme.SetTheme(config.Theme, p1 as Window);
            SnakeBar.DefaultOwner = new WindowOwner(true);

            //初始化数据库
            // 瓦片缓存库路径由组合根注入（B11.1）：池门面保留静态生命周期，但不再自己算路径
            TileCacheDbContextPool.Initialize(folderPaths.CachePath);
            await TileCacheDbContext.InitializeAsync();

            try
            {
                if (e.Args.Length > 0)
                {
                    string arg = e.Args[0];
                    MainWindow = arg switch
                    {
                        "gpx" => await MainWindowBase.CreateAndShowAsync(() => windowFactory.CreateGpxWindow()),
                        string s when s.EndsWith(".mbmpkg") => await MainWindowBase.CreateAndShowAsync(() => windowFactory.CreateMainWindow(), w => w.LoadFile = arg),
                        string s when s.EndsWith(".gpx") => await MainWindowBase.CreateAndShowAsync(() => windowFactory.CreateGpxWindow(), w => w.LoadFiles = e.Args),
                        _ => await MainWindowBase.CreateAndShowAsync(() => windowFactory.CreateMainWindow()),
                    };
                }
                else
                {
                    MainWindow = await MainWindowBase.CreateAndShowAsync(() => windowFactory.CreateMainWindow());
                }
            }
            //检测C++库
            catch (TargetInvocationException ex) when (ex.InnerException?.InnerException?.InnerException?.InnerException is DllNotFoundException)
            {
                SplashWindow.EnsureInvisible();
                Log.Error("启动失败", ex);

                var result = System.Windows.MessageBox.Show("启动失败，请确保C++2015-2019或更新版本的x86和x64已安装，检查ArcGIS相关dll。" + Environment.NewLine + ex.InnerException?.InnerException?.InnerException?.InnerException.Message + Environment.NewLine + "是否跳转到C++下载界面？", "MapBoard", MessageBoxButton.YesNo, MessageBoxImage.Error);
                if (result == MessageBoxResult.Yes)
                {
                    try
                    {
                        string url = "https://docs.microsoft.com/zh-cn/cpp/windows/latest-supported-vc-redist";
                        Process.Start(new ProcessStartInfo(url) { UseShellExecute = true });
                    }
                    catch
                    {
                    }
                }
                Shutdown();
                return;
            }

            //设置UI为压缩模式
            var xcr = Resources.MergedDictionaries.OfType<XamlControlsResources>().FirstOrDefault();
            if (xcr != null)
            {
                xcr.UseCompactResources = true;
            }
        }

        /// <summary>
        /// 建立服务容器。注册非地图服务与日志适配器；
        /// ViewModel 由各自对话框用运行时入参构造（它们需要图层集合之类的上下文，不适合交给容器）。
        /// </summary>
        private void ConfigureServices()
        {
            Microsoft.Extensions.DependencyInjection.ServiceCollection services = new Microsoft.Extensions.DependencyInjection.ServiceCollection();
            // B11.1：路径集合由组合根创建后注入；Core/Presentation/视图不再自己算路径
            services.AddSingleton<IFolderPaths>(folderPaths);
            // B11.1：扩展搜索从静态工具改成 DI 单例（构造注入 ISettingsService）
            services.AddSingleton<ExtensionService>();
            services.AddSingleton<MapBoard.Presentation.Services.IDialogService, MapBoard.UI.Services.DialogService>();
            // B9：Config 自己就是 ISettingsService（它继承 ObservableObject），不再需要包装类
            // B11.1：静态 Instance 已删除，设置只在组合根加载一次
            config = Config.Load(folderPaths.ConfigPath);
            services.AddSingleton<MapBoard.Presentation.Services.ISettingsService>(config);
            services.AddSingleton<MapBoard.Presentation.Services.INotificationService, MapBoard.UI.Services.NotificationService>();
            services.AddSingleton<MapBoard.Presentation.Services.ILoadingService, MapBoard.UI.Services.LoadingService>();
            services.AddSingleton<MapBoard.Presentation.Services.IFileDialogService, MapBoard.UI.Services.FileDialogService>();
            services.AddSingleton<MapBoard.Presentation.Services.ILoggerAdapter, MapBoard.UI.Services.AppLoggingAdapter>();
            services.AddSingleton<MapBoard.Presentation.Services.IPoiSearchService, MapBoard.UI.Services.PoiSearchService>();
            services.AddSingleton<MapBoard.Presentation.Services.IRouteSearchService, MapBoard.UI.Services.RouteSearchService>();
            services.AddSingleton<MapBoard.Presentation.Services.IReGeoCodeService, MapBoard.UI.Services.ReGeoCodeService>();
            services.AddSingleton<MapBoard.Mapping.IMapViewRegistry, MapBoard.Mapping.MapViewRegistry>();
            // B9 工作包 D：设置页/底图面板迁移后需要的三项
            services.AddSingleton<MapBoard.Presentation.Services.INavigator, MapBoard.UI.Services.Navigator>();
            services.AddSingleton<MapBoard.Presentation.Services.IBaseLayerService, MapBoard.UI.Services.BaseLayerService>();
            services.AddSingleton<MapBoard.Presentation.Services.ITileCacheService, MapBoard.UI.Services.TileCacheService>();
            // B9 工作包 H：主窗口的导入/导出编排（路径选择 + 动作，Window 由实现自己从当前主窗口取）
            services.AddSingleton<MapBoard.Presentation.Services.IMapFileService, MapBoard.UI.Services.MapFileService>();
            // B11.1：窗口与对话框工厂由容器自己解析（它们只收 IServiceProvider）
            services.AddSingleton<WindowFactory>();
            services.AddSingleton<MapViewPanelServices>();
            services.AddSingleton<DialogFactory>();
            Microsoft.Extensions.DependencyInjection.ServiceProvider provider = services.BuildServiceProvider();
            windowFactory = provider.GetRequiredService<WindowFactory>();
        }

        /// <summary>
        /// 初始化日志系统
        /// </summary>
        private void InitializeLogs()
        {
            Log = LogManager.GetLogger(GetType());
            RollingFileAppender fa = new RollingFileAppender()
            {
                AppendToFile = true,
                MaxSizeRollBackups = 100,
                StaticLogFileName = true,
                RollingStyle = RollingFileAppender.RollingMode.Date,
                Layout = new PatternLayout("[%date]-[%thread]-[%-p]-[%logger]-[%M] -> %message%newline%newline"),
                File = System.IO.Path.Combine(folderPaths.LogsPath, "MapBoard.log"),
            };
            fa.ActivateOptions();
            ((log4net.Repository.Hierarchy.Logger)Log.Logger).AddAppender(fa);

            Log.Info("程序启动");

            // Core 层不依赖 log4net，由这里注入日志出口（失败路径的日志由此进入主日志文件）
            MapBoard.Logging.AppLogging.ErrorHandler = (message, exception) => Log?.Error(message, exception);
            MapBoard.Logging.AppLogging.InfoHandler = message => Log?.Info(message);
            // Model 层同理（D11：旧版符号迁移失败要留痕），Model 不引用 Core，只能在宿主里接上
            MapBoard.Model.ModelLogging.ErrorHandler = (message, exception) => Log?.Error(message, exception);
        }

        /// <summary>
        /// 未捕获异常处理
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void UnhandledException_UnhandledExceptionCatched(object sender, MapBoard.Wpf.Program.UnhandledExceptionEventArgs e)
        {
            try
            {
                Log.Error("未捕获的异常", e.Exception);
                Dispatcher.Invoke(() =>
                {
                    var result = System.Windows.MessageBox.Show("程序发生异常，可能出现数据丢失等问题。是否关闭？" + Environment.NewLine + Environment.NewLine + e.Exception.ToString(), "MapBoard - 未捕获的异常", MessageBoxButton.YesNo, MessageBoxImage.Error);
                    if (result == MessageBoxResult.Yes)
                    {
                        Shutdown(-1);
                    }
                });
            }
            catch (Exception ex)
            {
            }
        }
    }
}
