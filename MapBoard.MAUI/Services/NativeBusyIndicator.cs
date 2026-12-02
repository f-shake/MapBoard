using Android.Content;
using Android.Views;
using Android.Widget;
using AndroidX.AppCompat.App;
using AlertDialog = AndroidX.AppCompat.App.AlertDialog;
using Google.Android.Material.Dialog;
using Microsoft.Maui.ApplicationModel;
using System;
using System.Diagnostics;

namespace MapBoard.Services
{
    /// <summary>
    /// 原生模态进度框。
    /// </summary>
    /// <remarks>
    /// 换掉原来那个 CommunityToolkit Popup：旧实现能点外面关掉而任务照跑，用户会以为失败了；
    /// 这里用不可取消的系统对话框，并且全进程只留一个实例，避免连续调用叠出好几层。
    /// </remarks>
    public sealed class NativeBusyIndicator
    {
        private static readonly Lazy<NativeBusyIndicator> instance = new(() => new NativeBusyIndicator());

        private AlertDialog dialog;
        private TextView messageView;
        private bool closeRequested;

        /// <summary>
        /// 已经排队、但主线程还没执行的 <see cref="Show"/> 次数。
        /// 只有它大于 0 时，"没有对话框时的 Close" 才表示"这一轮 Show 被撤销"；
        /// 否则会把这个标记留给下一次无关的 Show，导致快进快出一次之后，长任务永久没有进度框。
        /// </summary>
        private int queuedShows;

        public static NativeBusyIndicator Instance => instance.Value;

        /// <summary>
        /// 显示或更新提示文案。
        /// </summary>
        public void Show(string message)
        {
            System.Threading.Interlocked.Increment(ref queuedShows);
            MainThread.BeginInvokeOnMainThread(() =>
            {
                try
                {
                    System.Threading.Interlocked.Decrement(ref queuedShows);
                    if (closeRequested)
                    {
                        // 调用方在对话框真正显示出来之前就关掉了，这次就别显示了
                        closeRequested = false;
                        return;
                    }

                    if (dialog != null)
                    {
                        if (messageView != null)
                        {
                            messageView.Text = message ?? string.Empty;
                        }

                        return;
                    }

                    var activity = Platform.CurrentActivity;
                    if (activity == null || activity.IsFinishing || activity.IsDestroyed)
                    {
                        return;
                    }

                    messageView = new TextView(activity)
                    {
                        Text = message ?? string.Empty,
                    };
                    messageView.SetPadding(Dp(activity, 24), Dp(activity, 20), Dp(activity, 24), Dp(activity, 4));

                    var progress = new Android.Widget.ProgressBar(activity, null, Android.Resource.Attribute.ProgressBarStyleSmall);
                    progress.Indeterminate = true;

                    var layout = new LinearLayout(activity) { Orientation = Orientation.Horizontal };
                    layout.SetGravity(GravityFlags.CenterVertical);
                    layout.AddView(progress, new LinearLayout.LayoutParams(Dp(activity, 32), Dp(activity, 32)));
                    layout.AddView(messageView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WrapContent, ViewGroup.LayoutParams.WrapContent));

                    var builder = new MaterialAlertDialogBuilder(activity);
                    builder.SetView(layout);
                    builder.SetCancelable(false);

                    dialog = builder.Create();
                    dialog.SetCancelable(false);
                    dialog.DismissEvent += (_, _) => dialog = null;
                    dialog.Show();
                }
                catch (Exception ex)
                {
                    Debug.WriteLine($"显示进度框失败：{ex}");
                }
            });
        }

        /// <summary>
        /// 关闭。可重复调用；在 Show 之前调用会让随后那次 Show 直接作废。
        /// </summary>
        public void Close()
        {
            MainThread.BeginInvokeOnMainThread(() =>
            {
                try
                {
                    if (dialog == null)
                    {
                        if (System.Threading.Volatile.Read(ref queuedShows) > 0)
                        {
                            //这一轮 Show 还在主线程队列里排着，标记它作废
                            closeRequested = true;
                        }

                        return;
                    }

                    if (dialog.IsShowing)
                    {
                        dialog.Dismiss();
                    }

                    dialog = null;
                    messageView = null;
                }
                catch (Exception ex)
                {
                    Debug.WriteLine($"关闭进度框失败：{ex}");
                }
            });
        }

        /// <summary>
        /// 无条件收掉当前的进度框并清空状态。Activity 销毁时调用，避免句柄指向已销毁的窗口。
        /// </summary>
        public void Reset()
        {
            MainThread.BeginInvokeOnMainThread(() =>
            {
                try
                {
                    if (dialog != null && dialog.IsShowing)
                    {
                        dialog.Dismiss();
                    }
                }
                catch (Exception ex)
                {
                    Debug.WriteLine($"重置进度框失败：{ex}");
                }
                finally
                {
                    dialog = null;
                    messageView = null;
                    closeRequested = false;
                    System.Threading.Interlocked.Exchange(ref queuedShows, 0);
                }
            });
        }

        private static int Dp(Context context, double value)
        {
            var density = context.Resources?.DisplayMetrics?.Density ?? 1f;
            return (int)(value * density);
        }
    }
}
