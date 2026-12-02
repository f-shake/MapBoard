using MapBoard.Presentation.Models;
using System;

namespace MapBoard.Services
{
    /// <summary>
    /// 当前窗口的安全区（dp）。
    /// </summary>
    /// <remarks>
    /// 由平台层的 insets 监听器写入，界面层只读。这样旋转、分屏、换机型都由系统给值，
    /// 不再靠 status_bar_height 资源 id 去猜（B10.1 之前正是这么猜的，且在非 edge-to-edge
    /// 的窗口上还多补了一次，导致侧栏顶部多出一块空白）。
    /// </remarks>
    public static class SafeArea
    {
        private static SafeAreaInsets current = SafeAreaInsets.Zero;

        /// <summary>
        /// 安全区变化（旋转、分屏、手势导航切换）。
        /// </summary>
        public static event EventHandler<SafeAreaInsets> Changed;

        public static SafeAreaInsets Current => current;

        public static double Left => current.Left;

        public static double Top => current.Top;

        public static double Right => current.Right;

        public static double Bottom => current.Bottom;

        internal static void Update(SafeAreaInsets insets)
        {
            if (insets == current)
            {
                return;
            }

            current = insets;
            Changed?.Invoke(null, insets);
        }

        internal static void Reset()
        {
            Update(SafeAreaInsets.Zero);
        }
    }
}
