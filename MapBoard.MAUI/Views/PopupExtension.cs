using CommunityToolkit.Maui.Views;
using System;
using System.Threading.Tasks;

namespace MapBoard.Views
{
    /// <summary>
    /// 弹窗关闭的安全封装。
    /// </summary>
    /// <remarks>
    /// v2 的 <c>CloseAsync</c> 在“弹窗未显示/已关闭”时会同步抛 <see cref="PopupNotFoundException"/>，
    /// 不是 v1 那种静默返回；导航被取消时还会抛 <see cref="OperationCanceledException"/> 且弹窗保持打开。
    /// 这里把“已关闭”当幂等成功，其余异常一律记日志，保证即发即忘的 Task 不会变成未观察异常。
    /// </remarks>
    public static class PopupExtension
    {
        public static void TryClose(this Popup popup) => _ = CloseSafelyAsync(popup);

        public static void TryClose<T>(this Popup<T> popup, T result = default) => _ = CloseSafelyAsync(popup, result);

        private static async Task CloseSafelyAsync(Popup popup)
        {
            try
            {
                await popup.CloseAsync();
            }
            catch (PopupNotFoundException)
            {
                // 已经关闭，视为成功
            }
            catch (PopupBlockedException)
            {
                Diagnostics.MauiLog.Write("popup-errors.log", "关闭弹窗失败：被其它页面挡住");
            }
            catch (OperationCanceledException)
            {
                Diagnostics.MauiLog.Write("popup-errors.log", "关闭弹窗失败：导航已取消");
            }
            catch (Exception ex)
            {
                // 关闭入口是即发即忘的，漏掉的异常会让弹窗留在屏幕上且无人知道
                Diagnostics.MauiLog.Write("popup-errors.log", $"关闭弹窗失败：{ex}");
            }
        }

        private static async Task CloseSafelyAsync<T>(Popup<T> popup, T result)
        {
            try
            {
                await popup.CloseAsync(result);
            }
            catch (PopupNotFoundException)
            {
                // 已经关闭，视为成功
            }
            catch (PopupBlockedException)
            {
                Diagnostics.MauiLog.Write("popup-errors.log", "关闭弹窗失败：被其它页面挡住");
            }
            catch (OperationCanceledException)
            {
                Diagnostics.MauiLog.Write("popup-errors.log", "关闭弹窗失败：导航已取消");
            }
            catch (Exception ex)
            {
                Diagnostics.MauiLog.Write("popup-errors.log", $"关闭弹窗失败：{ex}");
            }
        }
    }
}
