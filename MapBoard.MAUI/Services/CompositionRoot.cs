using Microsoft.Extensions.DependencyInjection;
using System;

namespace MapBoard.Services
{
    /// <summary>
    /// 组合根访问器：给 MAUI 自己创建的对象（XAML 里的页面/控件、平台回调）取依赖用。
    /// </summary>
    /// <remarks>
    /// XAML 里的控件必须有无参构造函数，拿不到构造注入，这是 MAUI 的硬限制（B11 计划里“XAML 子视图由父视图注入”
    /// 只覆盖了页面自己声明的子视图；地图控件、原生对话框宿主这些由框架实例化的对象仍然需要这个边界）。
    /// 这里**不保存任何静态字段**，每次取的都是 MAUI 框架自己的服务容器，依赖只在 MauiProgram 注册一次，
    /// 因此不构成自造的静态单例；服务解析点仅限 MAUI 工程，共享层禁止出现。
    /// </remarks>
    internal static class CompositionRoot
    {
        /// <summary>
        /// MAUI 的服务容器；启动早期还没建立时直接抛，避免拿到 null 后在很远处才炸。
        /// </summary>
        public static IServiceProvider Container =>
            IPlatformApplication.Current?.Services
            ?? throw new InvalidOperationException("服务容器尚未初始化");

        /// <summary>
        /// 取一个必须存在的服务。
        /// </summary>
        public static T Get<T>() where T : class
        {
            return Container.GetRequiredService<T>();
        }
    }
}
