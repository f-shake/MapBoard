using System;
using System.Collections.Generic;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Threading;

namespace MapBoard.Wpf.Threading
{
    /// <summary>
    /// 在 UI 线程上分批处理集合。
    /// ArcGIS 的要素与几何对象必须在 UI 线程访问，但一次性遍历上万条会把窗口冻住：
    /// 每处理一批就让出一次调度器（后台优先级），让输入与渲染插进来。
    /// </summary>
    public static class UiThreadBatcher
    {
        /// <summary>
        /// 默认每批条数。万级数据约 50 批，单批在毫秒量级。
        /// </summary>
        public const int DefaultBatchSize = 200;

        /// <summary>
        /// 逐条处理，每批之间让出调度器。
        /// </summary>
        /// <remarks>
        /// 当前线程没有 <see cref="Dispatcher"/> 时（例如单测里跑在普通线程上）不退让，直接顺序执行——
        /// 那种场景本来就没有界面会被冻住。
        /// </remarks>
        public static async Task ForEachAsync<T>(
            IEnumerable<T> items,
            Action<T> action,
            int batchSize = DefaultBatchSize,
            CancellationToken token = default)
        {
            ArgumentNullException.ThrowIfNull(items);
            ArgumentNullException.ThrowIfNull(action);
            if (batchSize <= 0)
            {
                throw new ArgumentOutOfRangeException(nameof(batchSize), "批大小必须为正数");
            }

            bool canYield = Dispatcher.FromThread(Thread.CurrentThread) != null;
            int index = 0;
            foreach (T item in items)
            {
                token.ThrowIfCancellationRequested();
                action(item);
                index++;
                if (canYield && index % batchSize == 0)
                {
                    await Dispatcher.Yield(DispatcherPriority.Background);
                }
            }
        }

        /// <summary>
        /// 逐条转换并收集结果，每批之间让出调度器。
        /// </summary>
        public static async Task<List<R>> MapAsync<T, R>(
            IEnumerable<T> items,
            Func<T, R> selector,
            int batchSize = DefaultBatchSize,
            CancellationToken token = default)
        {
            ArgumentNullException.ThrowIfNull(selector);
            List<R> results = new List<R>();
            await ForEachAsync(items, p => results.Add(selector(p)), batchSize, token);
            return results;
        }
    }
}
