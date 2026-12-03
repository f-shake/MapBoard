using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="ISafeAreaService"/> 的安卓实现：由平台 insets 监听器写入，界面层与 ViewModel 只读。
    /// </summary>
    /// <remarks>
    /// B10.2 之前这是一个静态类（<c>SafeArea</c>）。改成注入的实例服务后，
    /// 静态访问点消失，测试里也可以直接构造一个假的四边值。
    /// </remarks>
    public sealed class SafeAreaService : ISafeAreaService
    {
        private SafeAreaInsets insets = SafeAreaInsets.Zero;

        /// <inheritdoc />
        public SafeAreaInsets Insets => insets;

        /// <inheritdoc />
        public event EventHandler<SafeAreaInsets> Changed;

        /// <summary>
        /// 由平台层在 insets 变化时写入。值没变时不触发事件，避免旋转过程中的抖动引发重排。
        /// </summary>
        public void Update(SafeAreaInsets value)
        {
            if (insets == value)
            {
                return;
            }
            insets = value;
            Changed?.Invoke(this, value);
        }
    }
}
