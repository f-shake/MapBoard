using MapBoard.Presentation.Services;
using MapBoard.UI;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Windows;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="ILoadingService"/> 的桌面实现：在活动窗口的加载遮罩上显示文案。
    /// </summary>
    /// <remarks>
    /// 计数按**窗口**分别记，不是全局记：两个窗口交错调用时，全局计数会让先结束的那个窗口
    /// 永远留着遮罩（可见且吃掉输入）。另外先让遮罩真正显示成功、再改计数——`ShowLoading`
    /// 在窗口内容不是 Grid 时会抛 `NotSupportedException`，先加计数就会永久泄漏。
    /// </remarks>
    public sealed class LoadingService : ILoadingService
    {
        private readonly object syncRoot = new object();

        private readonly Dictionary<WindowBase, int> counts = new Dictionary<WindowBase, int>();

        public IDisposable Begin(string message = null)
        {
            WindowBase window = InvokeOnUiThread(FindWindow);
            if (window == null)
            {
                return new EmptyScope();
            }

            // 锁必须在 UI 线程内部取：若在 Invoke 外面持锁，后台线程 Begin（持锁等 UI 线程）
            // 与 UI 线程上另一个 Scope.Dispose 的 End（等这把锁）会互等成死锁（复核第 3 轮指出）。
            InvokeOnUiThread(() =>
            {
                lock (syncRoot)
                {
                    // 先显示，失败了不记账（`ShowLoading` 在窗口内容不是 Grid 时会抛，异常照常抛给调用方）
                    window.ShowLoading(0, message);
                    counts.TryGetValue(window, out int count);
                    counts[window] = count + 1;
                }
                return 0;
            });
            return new Scope(this, window);
        }

        private static T InvokeOnUiThread<T>(Func<T> action)
        {
            if (Application.Current == null)
            {
                return default;
            }
            if (Application.Current.Dispatcher.CheckAccess())
            {
                return action();
            }
            return (T)Application.Current.Dispatcher.Invoke(action);
        }

        private static WindowBase FindWindow()
        {
            if (Application.Current == null)
            {
                return null;
            }
            Window active = Application.Current.Windows.Cast<Window>().FirstOrDefault(p => p.IsActive);
            if (active is WindowBase activeBase)
            {
                return activeBase;
            }
            return Application.Current.MainWindow as WindowBase;
        }

        private void End(WindowBase window)
        {
            InvokeOnUiThread(() =>
            {
                lock (syncRoot)
                {
                    if (window == null)
                    {
                        return 0;
                    }
                    if (!counts.TryGetValue(window, out int count))
                    {
                        return 0;
                    }
                    if (count <= 1)
                    {
                        counts.Remove(window);
                        window.HideLoading();
                    }
                    else
                    {
                        counts[window] = count - 1;
                    }
                    return 0;
                }
            });
        }

        private sealed class Scope : IDisposable
        {
            private LoadingService owner;
            private readonly WindowBase window;

            public Scope(LoadingService owner, WindowBase window)
            {
                this.owner = owner;
                this.window = window;
            }

            public void Dispose()
            {
                LoadingService current = owner;
                if (current == null)
                {
                    return;
                }
                owner = null;
                current.End(window);
            }
        }

        private sealed class EmptyScope : IDisposable
        {
            public void Dispose()
            {
            }
        }
    }
}
