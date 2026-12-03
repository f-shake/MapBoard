using Microsoft.Extensions.DependencyInjection;
using System;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// 对话框的创建工厂（B11.1：取代对话框内部的静态服务定位）。
    /// </summary>
    /// <remarks>
    /// 运行期上下文（图层集合、宿主窗口、地图视图等）作为 <c>runtimeArguments</c> 由调用方传入，
    /// 其余构造参数由容器解析——所以对话框构造函数里“服务参数”按类型可解析，“上下文参数”按类型匹配。
    /// 对话框都是瞬态窗口，除 <c>LayerDialogBase</c> 的“同一图层只开一个”缓存外不保持状态。
    /// </remarks>
    public sealed class DialogFactory
    {
        private readonly IServiceProvider services;

        public DialogFactory(IServiceProvider services)
        {
            this.services = services ?? throw new ArgumentNullException(nameof(services));
        }

        /// <summary>
        /// 创建一个对话框。运行期上下文参数按类型与构造函数匹配。
        /// </summary>
        public T Create<T>(params object[] runtimeArguments) where T : class
        {
            return ActivatorUtilities.CreateInstance<T>(services, runtimeArguments ?? Array.Empty<object>());
        }
    }
}
