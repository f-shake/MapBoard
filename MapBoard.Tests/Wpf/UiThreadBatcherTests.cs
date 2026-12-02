using MapBoard.Presentation.Threading;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Threading;
using Xunit;

namespace MapBoard.Tests.Wpf
{
    /// <summary>
    /// 分批让出的行为：必须真的在 UI 线程上跑，并且批间把调度器让出去，
    /// 否则“回 UI 线程”就会变成“把界面冻住”。
    /// </summary>
    /// <remarks>
    /// 采样器用的是 Send 优先级，所以这里的断言只能证明“没有长时间冻结”，
    /// **验证不了让出的优先级**：Background 让出由 App 启动时给
    /// <c>UiThreadBatcher.YieldAsync</c> 赋值保证；能区分优先级的调度器夹具留 B9。
    /// </remarks>
    public class UiThreadBatcherTests
    {
        [Fact]
        public void ForEachAsync_TenThousandItems_KeepsDispatcherResponsive()
        {
            RunOnStaThread(() =>
            {
                Dispatcher dispatcher = Dispatcher.CurrentDispatcher;
                List<double> gaps = new List<double>();
                Stopwatch sinceLastTick = Stopwatch.StartNew();
                DispatcherTimer sampler = new DispatcherTimer(
                    TimeSpan.FromMilliseconds(10),
                    DispatcherPriority.Send,
                    (s, e) =>
                    {
                        gaps.Add(sinceLastTick.Elapsed.TotalMilliseconds);
                        sinceLastTick.Restart();
                    },
                    dispatcher);

                int processed = 0;
                Exception failure = null;
                DispatcherFrame frame = new DispatcherFrame();
                dispatcher.InvokeAsync(async () =>
                {
                    try
                    {
                        await UiThreadBatcher.ForEachAsync(
                            Enumerable.Range(0, 10000),
                            p =>
                            {
                                processed++;
                                // 模拟读取 ArcGIS 要素的成本
                                Thread.SpinWait(3000);
                            });
                    }
                    catch (Exception ex)
                    {
                        failure = ex;
                    }
                    finally
                    {
                        sampler.Stop();
                        frame.Continue = false;
                    }
                });
                Dispatcher.PushFrame(frame);

                Assert.Null(failure);
                Assert.Equal(10000, processed);
                Assert.NotEmpty(gaps);
                double maxGap = gaps.Max();
                Assert.True(maxGap <= 200, $"最大帧间隔 {maxGap:F0} ms 超过 200 ms，界面会被冻住");
            });
        }

        [Fact]
        public async Task ForEachAsync_EmptyInput_CompletesWithoutTouchingItems()
        {
            int processed = 0;

            await UiThreadBatcher.ForEachAsync(Array.Empty<int>(), p => processed++);

            Assert.Equal(0, processed);
        }

        [Fact]
        public async Task MapAsync_ReturnsResultsInOrder()
        {
            List<int> results = await UiThreadBatcher.MapAsync(new[] { 3, 1, 2 }, p => p * 10);

            Assert.Equal(new[] { 30, 10, 20 }, results);
        }

        [Fact]
        public async Task ForEachAsync_CancelledToken_ThrowsAndStopsEarly()
        {
            using CancellationTokenSource cts = new CancellationTokenSource();
            int processed = 0;

            await Assert.ThrowsAsync<OperationCanceledException>(() =>
                UiThreadBatcher.ForEachAsync(
                    Enumerable.Range(0, 1000),
                    p =>
                    {
                        processed++;
                        if (processed == 10)
                        {
                            cts.Cancel();
                        }
                    },
                    token: cts.Token));

            Assert.Equal(10, processed);
        }

        [Fact]
        public async Task MapAsync_ThrowingSelector_PropagatesException()
        {
            await Assert.ThrowsAsync<InvalidOperationException>(() =>
                UiThreadBatcher.MapAsync<int, int>(new[] { 1 }, (int p) => throw new InvalidOperationException("boom")));
        }

        private static void RunOnStaThread(Action action)
        {
            Exception failure = null;
            Thread thread = new Thread(() =>
            {
                try
                {
                    action();
                }
                catch (Exception ex)
                {
                    failure = ex;
                }
            });
            thread.SetApartmentState(ApartmentState.STA);
            thread.Start();
            thread.Join();
            if (failure != null)
            {
                throw new InvalidOperationException("STA 线程里失败：" + failure.Message, failure);
            }
        }
    }
}
