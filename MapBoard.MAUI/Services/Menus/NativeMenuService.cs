using Android.Content;
using Android.Views;
using Google.Android.Material.Dialog;
using Microsoft.Maui.ApplicationModel;
using Microsoft.Maui.Platform;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading.Tasks;
using MauiView = Microsoft.Maui.Controls.View;
using Activity = Android.App.Activity;
using MauiApp = Microsoft.Maui.Controls.Application;

namespace MapBoard.Services.Menus
{
    /// <summary>
    /// 用 Android 原生控件弹菜单：无标题走 <see cref="Android.Widget.PopupMenu"/>，
    /// 有标题走 Material 对话框列表。
    /// </summary>
    /// <remarks>
    /// 原生控件自己负责“下方放不下就向上翻、左右不越界、超长可滚动”，B10 那套坐标计算与
    /// 列表行锚点偏移的问题因此一并消失。
    /// </remarks>
    public sealed class NativeMenuService : IMenuService
    {
        public Task<int> ShowMenuAsync(MauiView anchor, IReadOnlyList<PopupMenuItem> items, string title = null)
        {
            var tcs = new TaskCompletionSource<int>();
            if (items == null || items.Count == 0)
            {
                tcs.SetResult(-1);
                return tcs.Task;
            }

            MainThread.BeginInvokeOnMainThread(() =>
            {
                try
                {
                    var activity = Platform.CurrentActivity;
                    if (activity == null || activity.IsFinishing || activity.IsDestroyed)
                    {
                        tcs.TrySetResult(-1);
                        return;
                    }

                    if (string.IsNullOrEmpty(title))
                    {
                        ShowPopupMenu(activity, anchor, items, tcs);
                    }
                    else
                    {
                        ShowItemDialog(activity, items, title, tcs);
                    }
                }
                catch (Exception ex)
                {
                    Debug.WriteLine($"原生菜单显示失败：{ex}");
                    tcs.TrySetResult(-1);
                }
            });

            return tcs.Task;
        }

        /// <summary>
        /// 当前还开着的菜单/列表对话框。Activity 销毁时用来兜底关闭，避免 WindowLeaked。
        /// </summary>
        private static WeakReference<Android.Widget.PopupMenu> currentMenu;

        private static WeakReference<AndroidX.AppCompat.App.AlertDialog> currentDialog;

        /// <summary>
        /// 收起还开着的原生菜单与列表对话框。Activity 销毁时调用。
        /// </summary>
        public static void DismissAll()
        {
            try
            {
                if (currentMenu != null && currentMenu.TryGetTarget(out var menu))
                {
                    menu.Dismiss();
                }
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"关闭原生菜单失败：{ex}");
            }

            try
            {
                if (currentDialog != null && currentDialog.TryGetTarget(out var dialog) && dialog.IsShowing)
                {
                    dialog.Dismiss();
                }
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"关闭列表对话框失败：{ex}");
            }
        }

        private static void ShowPopupMenu(Activity activity, MauiView anchor, IReadOnlyList<PopupMenuItem> items, TaskCompletionSource<int> tcs)
        {
            var platformAnchor = GetPlatformView(anchor);
            if (platformAnchor == null)
            {
                // 还拿不到平台控件时退回对话框列表，至少不让用户点了没反应
                ShowItemDialog(activity, items, null, tcs);
                return;
            }

            var menu = new Android.Widget.PopupMenu(activity, platformAnchor);
            currentMenu = new WeakReference<Android.Widget.PopupMenu>(menu);
            var nativeMenu = menu.Menu;
            if (nativeMenu == null)
            {
                tcs.TrySetResult(-1);
                return;
            }

            for (var i = 0; i < items.Count; i++)
            {
                var menuItem = nativeMenu.Add(0, i, i, items[i].Text ?? string.Empty);
                menuItem?.SetEnabled(items[i].IsEnabled);
            }

            menu.MenuItemClick += (_, e) => tcs.TrySetResult(e.Item?.ItemId ?? -1);
            menu.DismissEvent += (_, _) => tcs.TrySetResult(-1);
            menu.Show();
        }

        private static void ShowItemDialog(Activity activity, IReadOnlyList<PopupMenuItem> items, string title, TaskCompletionSource<int> tcs)
        {
            var texts = new string[items.Count];
            for (var i = 0; i < items.Count; i++)
            {
                texts[i] = items[i].Text ?? string.Empty;
            }

            var builder = new MaterialAlertDialogBuilder(activity);
            if (!string.IsNullOrEmpty(title))
            {
                builder.SetTitle(title);
            }

            builder.SetItems(texts, (_, e) => tcs.TrySetResult(e.Which));
            builder.SetNegativeButton("取消", (_, _) => tcs.TrySetResult(-1));
            builder.SetCancelable(true);

            var dialog = builder.Create();
            currentDialog = new WeakReference<AndroidX.AppCompat.App.AlertDialog>(dialog);
            dialog.DismissEvent += (_, _) => tcs.TrySetResult(-1);
            dialog.Show();
        }

        private static Android.Views.View GetPlatformView(MauiView view)
        {
            if (view == null)
            {
                return null;
            }

            if (view.Handler?.PlatformView is Android.Views.View platformView)
            {
                return platformView;
            }

            var context = MauiApp.Current?.Windows?.FirstOrDefault()?.Page?.Handler?.MauiContext;
            return context == null ? null : view.ToPlatform(context);
        }
    }
}
