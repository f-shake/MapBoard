using MapBoard.IO;
using MapBoard.UI.GpxToolbox;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Threading.Tasks;
using JKang.IpcServiceFramework.Client;
using JKang.IpcServiceFramework.Hosting;
using MapBoard.UI;
using MapBoard.Wpf;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.Hosting;
using Microsoft.Extensions.Logging;

namespace MapBoard.Util
{
    /// <summary>
    /// 进程间通信的管道帮助类。
    /// </summary>
    /// <remarks>
    /// B11.1 起改为实例类：单实例转发要能创建 GPX 窗口，而创建走 <see cref="WindowFactory"/>，
    /// 不能再像原来那样从静态 helper 里取。
    /// </remarks>
    public sealed class PipeHelper
    {
        public interface IPipeService
        {
            void LoadGpxs(IList<string> files);
        }

        public sealed class PipeService : IPipeService
        {
            private readonly WindowFactory windows;

            public PipeService(WindowFactory windows)
            {
                this.windows = windows ?? throw new ArgumentNullException(nameof(windows));
            }

            public async void LoadGpxs(IList<string> files)
            {
                await App.Current.Dispatcher.InvokeAsync(async () =>
                {
                    GpxWindow gpxWindow;
                    if (App.Current.Windows.OfType<GpxWindow>().Any())
                    {
                        gpxWindow = App.Current.Windows.OfType<GpxWindow>().First();
                    }
                    else
                    {
                        gpxWindow = await MainWindowBase.CreateAndShowAsync(() => windows.CreateGpxWindow());
                    }
                    gpxWindow.BringToFront();
                    await gpxWindow.LoadGpxFilesAsync(files);
                });
            }
        }

        private readonly WindowFactory windows;

        private IHost host;

        public PipeHelper(WindowFactory windows)
        {
            this.windows = windows ?? throw new ArgumentNullException(nameof(windows));
        }

        public void StartHost()
        {
            IHost built = Host.CreateDefaultBuilder()
                .ConfigureServices(services =>
                {
                    services.AddSingleton(windows);
                    services.AddSingleton<IPipeService, PipeService>();
                })
                .ConfigureIpcHost(builder =>
                {
                    //用命名管道会有问题：Kang.IpcServiceFramework.IpcCommunicationException: Invalid message header length must be 4 but was 0
                    builder.AddTcpEndpoint<IPipeService>(IPAddress.Loopback, 23456);
                })
                .ConfigureLogging(builder =>
                {
                    builder.SetMinimumLevel(LogLevel.Debug);
                })
                .Build();
            built.Start();
            host = built;
        }

        /// <summary>
        /// 把 GPX 文件转发给已经运行的实例（第二个实例启动时用）。
        /// </summary>
        /// <remarks>
        /// 只是连一下 IPC 客户端，不依赖 <see cref="PipeHelper"/> 实例状态，所以保持静态：
        /// 第二个实例的流程在创建 <see cref="PipeHelper"/> 之前就要用它（B11.1 复核发现）。
        /// </remarks>
        public static async Task LoadGpxs(IList<string> files)
        {
            ServiceProvider serviceProvider = new ServiceCollection()
                .AddTcpIpcClient<IPipeService>("c", IPAddress.Loopback, 23456)
                .BuildServiceProvider();
            IIpcClientFactory<IPipeService> clientFactory = serviceProvider.GetRequiredService<IIpcClientFactory<IPipeService>>();
            IIpcClient<IPipeService> client = clientFactory.CreateClient("c");
            await client.InvokeAsync(p => p.LoadGpxs(files));
            serviceProvider.Dispose();
        }
    }
}
