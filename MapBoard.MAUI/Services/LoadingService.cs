using MapBoard.Presentation.Services;
using System;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="ILoadingService"/> 的安卓实现：转发到原生不可取消进度框。
    /// </summary>
    /// <remarks>
    /// 进度框是窗口级的唯一实例，嵌套调用必须按引用计数配对，否则内层 Dispose 会把外层的框也关掉。
    /// 进度框本身由容器以单例提供，这里不再有静态访问点。
    /// </remarks>
    public sealed class LoadingService : ILoadingService
    {
        private readonly NativeBusyIndicator indicator;

        private int depth;

        /// <summary>
        /// 代际号。<see cref="Reset"/> 之后旧句柄再 Dispose 不能关掉新一轮的进度框。
        /// </summary>
        private int generation;

        public LoadingService(NativeBusyIndicator indicator)
        {
            this.indicator = indicator ?? throw new ArgumentNullException(nameof(indicator));
        }

        /// <inheritdoc />
        public IDisposable Begin(string message = null)
        {
            // 原生进度框是进程内唯一实例，重复 Show 只会更新文案
            indicator.Show(message);
            depth++;
            return new Handle(this, generation);
        }

        /// <summary>
        /// 无条件收掉当前的进度框并清空状态。Activity 销毁时调用，避免句柄指向已销毁的窗口。
        /// </summary>
        public void Reset()
        {
            depth = 0;
            generation++;
            indicator.Reset();
        }

        private void End(int handleGeneration)
        {
            // Reset 之前拿到的句柄已经作废，不能再影响新一轮的计数与进度框
            if (handleGeneration != generation || depth == 0)
            {
                return;
            }
            depth--;
            if (depth == 0)
            {
                indicator.Close();
            }
        }

        private sealed class Handle : IDisposable
        {
            private readonly int generation;

            private LoadingService owner;

            public Handle(LoadingService owner, int generation)
            {
                this.owner = owner;
                this.generation = generation;
            }

            public void Dispose()
            {
                LoadingService service = owner;
                owner = null;
                service?.End(generation);
            }
        }
    }
}
