using System;
using System.Collections.Generic;
using System.Threading;
using System.Threading.Tasks;

namespace MapBoard.Presentation.Threading
{
    /// <summary>
    /// 在 UI 线程上分批处理集合。
    /// ArcGIS 的要素与几何对象必须在 UI 线程访问，但一次性遍历上万条会把窗口冻住：
    /// 每处理一批就让出一次调度器，让输入与渲染插进来。
    /// </summary>
    /// <remarks>
    /// B8 把这份实现从界面层工程下沉到共享层：界面层不能反向引用业务工程，
    /// 而属性表、查询、选择统计三个 ViewModel 都要用它。
    /// <para>
    /// 让出的优先级由 <see cref="YieldAsync"/> 决定。默认的 <c>Task.Yield()</c> 走
    /// <c>DispatcherSynchronizationContext.Post</c>，排在 <c>Normal</c>（9），高于
    /// Input（5）与 Render（7）——续体会一直抢在输入/重绘前面。**界面层必须在启动时**
    /// 把它替换成 <c>Dispatcher.Yield(DispatcherPriority.Background)</c>（见 <c>App</c>），
    /// 否则 B7 修 D08 的“让出”意义会丢失。
    /// </para>
    /// </remarks>
    public static class UiThreadBatcher
    {
        /// <summary>
        /// 默认每批条数。万级数据约 50 批，单批在毫秒量级。
        /// </summary>
        public const int DefaultBatchSize = 200;

        /// <summary>
        /// 批间让出的策略。默认低开销的 <c>Task.Yield()</c>；界面层应替换成低优先级的调度器让出。
        /// </summary>
        public static Func<Task> YieldAsync { get; set; } = async () => await Task.Yield();

        /// <summary>
        /// 逐条处理，每批之间让出调度器。
        /// </summary>
        /// <remarks>
        /// 当前线程没有 <see cref="SynchronizationContext"/> 时（例如单测里跑在普通线程上）
        /// 不退让，直接顺序执行——那种场景本来就没有界面会被冻住。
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

            bool canYield = SynchronizationContext.Current != null;
            int index = 0;
            foreach (T item in items)
            {
                token.ThrowIfCancellationRequested();
                action(item);
                index++;
                if (canYield && index % batchSize == 0)
                {
                    await YieldAsync();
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
