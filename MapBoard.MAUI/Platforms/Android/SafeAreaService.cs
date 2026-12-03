using Android.Views;
using AndroidX.Core.View;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;

namespace MapBoard.Platforms.Android
{
    /// <summary>
    /// 把窗口 insets 换算成 dp 后写进 <see cref="ISafeAreaService"/>。
    /// </summary>
    /// <remarks>
    /// .NET MAUI 10 起窗口一律 edge-to-edge，框架还会按 <c>SafeAreaEdges</c> 给 Layout 补系统栏内边距。
    /// 这里的做法是：页面与所有内层 Layout 在 XAML 里显式写 <c>SafeAreaEdges="None"</c>（页面从 y=0 开始），
    /// 需要让开的控件（侧栏、底栏、对话框）再由 <see cref="ISafeAreaService"/> 的订阅者按四边各补一次。
    /// 本类只负责读出 insets，不再改动视图树的 padding。
    /// </remarks>
    internal static class SafeAreaService
    {
        public static void Attach(global::Android.App.Activity activity, ISafeAreaService target)
        {
            var window = activity.Window;
            var decorView = window?.DecorView;
            if (window == null || decorView == null || target == null)
            {
                return;
            }

            ViewCompat.SetOnApplyWindowInsetsListener(decorView, new InsetsListener(activity, target));
            decorView.RequestApplyInsets();
        }
    }

    /// <summary>
    /// 读出系统栏与挖孔 inset，取两者在每一侧的最大值写进共享的安全区。
    /// </summary>
    /// <remarks>
    /// B10.2 只读了 <c>SystemBars()</c>，横屏左侧的挖孔当时是靠 MAUI 给内层 Layout 自动补的内边距让开的，
    /// 那是隐式行为（D85）。改成显式读取 <c>DisplayCutout()</c> 后，界面层按四边补留白就能自己保证不压到挖孔。
    /// 两者相加会重复，所以取每侧最大值。
    /// </remarks>
    internal sealed class InsetsListener : Java.Lang.Object, IOnApplyWindowInsetsListener
    {
        private readonly global::Android.App.Activity activity;

        private readonly ISafeAreaService target;

        public InsetsListener(global::Android.App.Activity activity, ISafeAreaService target)
        {
            this.activity = activity;
            this.target = target;
        }

        public WindowInsetsCompat OnApplyWindowInsets(global::Android.Views.View view, WindowInsetsCompat insets)
        {
            if (insets == null)
            {
                return null;
            }

            var bars = insets.GetInsets(WindowInsetsCompat.Type.SystemBars());
            var cutout = insets.GetInsets(WindowInsetsCompat.Type.DisplayCutout());
            var density = activity.Resources?.DisplayMetrics?.Density ?? 1f;
            if (density <= 0)
            {
                density = 1f;
            }

            if (target is not MapBoard.Services.SafeAreaService impl)
            {
                return insets;
            }

            impl.Update(new SafeAreaInsets(
                Math.Max(bars.Left, cutout.Left) / density,
                Math.Max(bars.Top, cutout.Top) / density,
                Math.Max(bars.Right, cutout.Right) / density,
                Math.Max(bars.Bottom, cutout.Bottom) / density));

            return insets;
        }
    }
}
