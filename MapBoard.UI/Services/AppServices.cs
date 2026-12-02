using Microsoft.Extensions.DependencyInjection;
using System;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// 桌面端的服务定位入口。
    /// </summary>
    /// <remarks>
    /// 这是 B6 的过渡设施：调用点大量是静态帮助类（菜单、工具条），本批不做构造注入改造，
    /// 由 B8/B9 在迁移各面板/窗口时逐步换成构造函数注入。未初始化时直接抛，
    /// 不返回 null——静默的 null 会让故障发生在很远的地方。
    /// </remarks>
    public static class AppServices
    {
        private static IServiceProvider provider;

        /// <summary>
        /// 是否已经初始化。
        /// </summary>
        public static bool IsInitialized => provider != null;

        /// <summary>
        /// 由 App 在启动时调用。
        /// </summary>
        public static void Initialize(IServiceProvider serviceProvider)
        {
            provider = serviceProvider ?? throw new ArgumentNullException(nameof(serviceProvider));
        }

        /// <summary>
        /// 取一个必须存在的服务。
        /// </summary>
        public static T GetRequiredService<T>()
        {
            return GetProvider().GetRequiredService<T>();
        }

        /// <summary>
        /// 取一个可能不存在的服务。
        /// </summary>
        public static T GetService<T>() where T : class
        {
            return GetProvider().GetService<T>();
        }

        private static IServiceProvider GetProvider()
        {
            IServiceProvider current = provider;
            if (current == null)
            {
                throw new InvalidOperationException("服务容器尚未初始化");
            }
            return current;
        }
    }
}
