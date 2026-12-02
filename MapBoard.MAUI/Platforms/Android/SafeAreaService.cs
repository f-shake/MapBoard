using Android.Views;
using AndroidX.Core.View;
using MapBoard.Presentation.Models;
using System;
using System.Diagnostics;

namespace MapBoard.Platforms.Android
{
    /// <summary>
    /// 把窗口 insets 换算成 dp 后写进 <see cref="MapBoard.Services.SafeArea"/>。
    /// </summary>
    /// <remarks>
    /// .NET MAUI 10 起窗口一律 edge-to-edge，框架还会按 <c>SafeAreaEdges</c> 给 Layout 补系统栏内边距。
    /// 这里的做法是：页面与各 Layout 在 XAML 里显式写 <c>SafeAreaEdges="None"</c>（页面从 y=0 开始），
    /// 需要让开的控件（侧栏、底栏、对话框）再由 <see cref="MapBoard.Services.SafeArea"/> 的订阅者按需补一次。
    /// 本类只负责读出 insets，不再改动视图树的 padding。
    /// </remarks>
    internal static class SafeAreaService
    {
        public static void Attach(global::Android.App.Activity activity)
        {
            var window = activity.Window;
            var decorView = window?.DecorView;
            if (window == null || decorView == null)
            {
                return;
            }

            ViewCompat.SetOnApplyWindowInsetsListener(decorView, new InsetsListener(activity));
            decorView.RequestApplyInsets();
        }
    }

    /// <summary>
    /// 读出系统栏 inset 并写进共享的安全区。
    /// </summary>
    internal sealed class InsetsListener : Java.Lang.Object, IOnApplyWindowInsetsListener
    {
        private readonly global::Android.App.Activity activity;

        public InsetsListener(global::Android.App.Activity activity)
        {
            this.activity = activity;
        }

        public WindowInsetsCompat OnApplyWindowInsets(global::Android.Views.View view, WindowInsetsCompat insets)
        {
            if (insets == null)
            {
                return null;
            }

            var bars = insets.GetInsets(WindowInsetsCompat.Type.SystemBars());
            var density = activity.Resources?.DisplayMetrics?.Density ?? 1f;
            if (density <= 0)
            {
                density = 1f;
            }

            global::MapBoard.Services.SafeArea.Update(new SafeAreaInsets(
                bars.Left / density,
                bars.Top / density,
                bars.Right / density,
                bars.Bottom / density));

            return insets;
        }
    }
}
