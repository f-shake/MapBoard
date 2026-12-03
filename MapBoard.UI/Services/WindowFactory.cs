using MapBoard.UI.GpxToolbox;
using Microsoft.Extensions.DependencyInjection;
using System;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// 主窗口/GpxWindow 的创建工厂（B11.1：取代窗口内部的静态服务定位）。
    /// </summary>
    /// <remarks>
    /// 主窗口与 GPX 窗口都由容器按瞬态创建：设置里「重启应用」与单实例转发的“再开一个 GPX 窗口”
    /// 都要求拿新实例，所以不能注册成单例。窗口类本身不收运行期参数，直接由容器构造。
    /// </remarks>
    public sealed class WindowFactory
    {
        private readonly IServiceProvider services;

        public WindowFactory(IServiceProvider services)
        {
            this.services = services ?? throw new ArgumentNullException(nameof(services));
        }

        /// <summary>
        /// 创建主窗口（未显示）。
        /// </summary>
        public MainWindow CreateMainWindow()
        {
            return ActivatorUtilities.CreateInstance<MainWindow>(services);
        }

        /// <summary>
        /// 创建 GPX 工具箱窗口（未显示）。
        /// </summary>
        public GpxWindow CreateGpxWindow()
        {
            return ActivatorUtilities.CreateInstance<GpxWindow>(services);
        }
    }
}
