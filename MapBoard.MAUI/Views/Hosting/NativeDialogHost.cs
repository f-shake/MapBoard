using Android.Content;
using Android.Views;
using Android.Widget;
using AndroidX.AppCompat.App;
using Google.Android.Material.Dialog;
using Microsoft.Maui.ApplicationModel;
using Microsoft.Maui.Platform;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading.Tasks;
using MauiApp = Microsoft.Maui.Controls.Application;
using MauiView = Microsoft.Maui.Controls.View;
using AView = Android.Views.View;
using Activity = Android.App.Activity;
using AlertDialog = AndroidX.AppCompat.App.AlertDialog;

namespace MapBoard.Views.Hosting
{
    /// <summary>
    /// 把 MAUI 内容装进 Android 原生对话框。
    /// </summary>
    /// <remarks>
    /// 换成原生宿主是为了从根上解决“白框 + 31dp 黑带 + 弹窗被内容撑满屏”那一类问题：
    /// 系统负责遮罩、圆角、按钮与尺寸上限，我们只提供正文。标题栏与按钮由这里统一画，
    /// 内容视图不要再自带一套。
    /// </remarks>
    public static class NativeDialogHost
    {
        private static readonly List<AlertDialog> openDialogs = new();

        /// <summary>
        /// 显示对话框。
        /// </summary>
        /// <param name="content">正文视图。</param>
        /// <param name="options">外观与按钮。</param>
        /// <param name="onPrimary">点主按钮时的回调；返回 false 表示校验失败、对话框保持打开。</param>
        /// <returns>true 表示点了主按钮且校验通过；false 表示取消、返回键或校验未通过。</returns>
        public static Task<bool> ShowAsync(MauiView content, DialogOptions options, Func<Task<bool>> onPrimary = null)
        {
            var tcs = new TaskCompletionSource<bool>();
            if (options == null)
            {
                throw new ArgumentNullException(nameof(options));
            }

            MainThread.BeginInvokeOnMainThread(() =>
            {
                try
                {
                    ShowCore(content, options, onPrimary, tcs);
                }
                catch (Exception ex)
                {
                    Debug.WriteLine($"原生对话框显示失败：{ex}");
                    tcs.TrySetResult(false);
                }
            });

            return tcs.Task;
        }

        /// <summary>
        /// 关掉最近打开的那个对话框（对话框内的动作需要主动收场时用，例如属性表里点“选择”后回到地图）。
        /// </summary>
        public static void CloseCurrent()
        {
            if (openDialogs.Count == 0)
            {
                return;
            }

            var dialog = openDialogs[^1];
            try
            {
                if (dialog.IsShowing)
                {
                    dialog.Dismiss();
                }
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"关闭原生对话框失败：{ex}");
            }
        }

        /// <summary>
        /// 关闭所有还开着的对话框（Activity 销毁时兜底，避免泄漏与 ObjectDisposedException）。
        /// </summary>
        public static void DismissAll()
        {
            foreach (var dialog in openDialogs.ToArray())
            {
                try
                {
                    if (dialog.IsShowing)
                    {
                        dialog.Dismiss();
                    }
                }
                catch (Exception ex)
                {
                    Debug.WriteLine($"关闭原生对话框失败：{ex}");
                }
            }

            openDialogs.Clear();
        }

        private static void ShowCore(MauiView content, DialogOptions options, Func<Task<bool>> onPrimary, TaskCompletionSource<bool> tcs)
        {
            var activity = Platform.CurrentActivity;
            if (activity == null || activity.IsFinishing || activity.IsDestroyed)
            {
                tcs.TrySetResult(false);
                return;
            }

            var mauiContext = MauiApp.Current?.Windows?.FirstOrDefault()?.Page?.Handler?.MauiContext;
            if (mauiContext == null || content == null)
            {
                tcs.TrySetResult(false);
                return;
            }

            AView body = content.ToPlatform(mauiContext);
            if (!options.FullScreen)
            {
                var scroll = new Android.Widget.ScrollView(activity) { FillViewport = true };
                scroll.AddView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MatchParent, ViewGroup.LayoutParams.WrapContent));
                body = scroll;
            }

            var builder = new MaterialAlertDialogBuilder(activity);
            LinearLayout titleLayout = null;
            TextView closeButton = null;
            if (!string.IsNullOrEmpty(options.Title))
            {
                (titleLayout, closeButton) = BuildTitle(activity, options.Title);
                builder.SetCustomTitle(titleLayout);
            }

            builder.SetView(body);
            if (!options.Cancelable)
            {
                builder.SetCancelable(false);
            }

            if (options.PrimaryText != null)
            {
                builder.SetPositiveButton(options.PrimaryText, (EventHandler<DialogClickEventArgs>)null);
            }

            if (options.SecondaryText != null)
            {
                builder.SetNegativeButton(options.SecondaryText, (EventHandler<DialogClickEventArgs>)null);
            }

            var dialog = builder.Create();
            var accepted = false;
            var busy = false;

            if (closeButton != null)
            {
                // 关闭按钮必须在 Create 之后才拿得到对话框实例：标题是 builder 先建的，
                // 那会儿没有 dialog 可关。
                closeButton.Click += (_, _) => dialog.Dismiss();
            }

            dialog.ShowEvent += (_, _) =>
            {
                ApplySize(dialog, options, activity);

                if (options.PrimaryText != null)
                {
                    var button = dialog.GetButton((int)DialogButtonType.Positive);
                    if (button != null)
                    {
                        button.Click += async (_, _) =>
                        {
                            if (busy)
                            {
                                return;
                            }

                            busy = true;
                            try
                            {
                                // 校验失败时不能让对话框关掉：原生按钮默认点一下就 Dismiss，
                                // 所以这里把点击接管过来，由我们自己决定何时关闭。
                                if (onPrimary == null || await onPrimary())
                                {
                                    accepted = true;
                                    dialog.Dismiss();
                                }
                            }
                            catch (Exception ex)
                            {
                                Debug.WriteLine($"对话框主按钮执行失败：{ex}");
                            }
                            finally
                            {
                                busy = false;
                            }
                        };
                    }
                }

                if (options.SecondaryText != null)
                {
                    var button = dialog.GetButton((int)DialogButtonType.Negative);
                    if (button != null)
                    {
                        button.Click += (_, _) => dialog.Dismiss();
                    }
                }
            };

            dialog.DismissEvent += (_, _) =>
            {
                openDialogs.Remove(dialog);
                tcs.TrySetResult(accepted);
            };

            openDialogs.Add(dialog);
            dialog.Show();
        }

        private static void ApplySize(AlertDialog dialog, DialogOptions options, Activity activity)
        {
            var window = dialog.Window;
            if (window == null)
            {
                return;
            }

            var density = activity.Resources?.DisplayMetrics?.Density ?? 1f;

            if (options.FullScreen)
            {
                //整屏弹窗（属性表）会一直铺到屏幕底，需按导航条/手势条高度收一点，
                //否则底部分页栏会被压在导航条下面。
                //注意两点：① 不能给 DecorView 加 padding —— 那样会改变对话框窗口的测量，普通弹窗会被撑宽并裁掉左侧内容（真机复现过）；
                //② 必须把窗口贴顶（Dialog 默认是 CENTER），否则减掉的高度会被上下均分，底部仍会被导航条压住一半、顶部还多出一条空带。
                var bottomInset = MapBoard.Services.CompositionRoot.Get<global::MapBoard.Presentation.Services.ISafeAreaService>().Insets.Bottom;
                var availableHeightPx = GetWindowHeightPx(activity);
                var heightPx = (int)(availableHeightPx - (bottomInset * density));

                window.SetGravity(GravityFlags.Top);
                window.SetLayout(
                    ViewGroup.LayoutParams.MatchParent,
                    heightPx > 0 ? heightPx : ViewGroup.LayoutParams.MatchParent);
                return;
            }

            var screenWidthPx = activity.Resources?.DisplayMetrics?.WidthPixels ?? 0;
            var maxWidthDp = options.MaxWidth ?? 720;
            var widthPx = Math.Min((int)(maxWidthDp * density), (int)(screenWidthPx * 0.92));
            window.SetLayout(widthPx, ViewGroup.LayoutParams.WrapContent);
        }

        private static (LinearLayout Layout, TextView CloseButton) BuildTitle(Context context, string title)
        {
            var layout = new LinearLayout(context) { Orientation = Orientation.Horizontal };
            layout.SetGravity(GravityFlags.CenterVertical);
            layout.SetPadding(Dp(context, 20), Dp(context, 16), Dp(context, 12), Dp(context, 4));

            var text = new TextView(context) { Text = title };
            text.SetTextSize(Android.Util.ComplexUnitType.Sp, 20);
            layout.AddView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WrapContent, 1f));

            var close = new TextView(context)
            {
                Text = "×",
                Gravity = GravityFlags.Center,
            };
            close.SetTextSize(Android.Util.ComplexUnitType.Sp, 22);
            close.SetPadding(Dp(context, 12), Dp(context, 4), Dp(context, 12), Dp(context, 4));
            close.Clickable = true;
            layout.AddView(close, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WrapContent, ViewGroup.LayoutParams.WrapContent));

            return (layout, close);
        }

        private static int Dp(Context context, double value)
        {
            var density = context.Resources?.DisplayMetrics?.Density ?? 1f;
            return (int)(value * density);
        }

        /// <summary>
        /// 取当前窗口的可用高度（px）。
        /// </summary>
        /// <remarks>
        /// API 30 起用 <c>WindowManager.CurrentWindowMetrics</c>，分屏/多窗口下才是真实窗口高度；
        /// 更低版本退回 <c>DisplayMetrics.HeightPixels</c>（该 API 已被标记弃用，仅作兜底）。
        /// </remarks>
        private static int GetWindowHeightPx(Activity activity)
        {
            if (global::Android.OS.Build.VERSION.SdkInt >= global::Android.OS.BuildVersionCodes.R)
            {
                var bounds = activity.WindowManager?.CurrentWindowMetrics?.Bounds;
                if (bounds != null)
                {
                    return bounds.Height();
                }
            }

            return activity.Resources?.DisplayMetrics?.HeightPixels ?? 0;
        }
    }
}
