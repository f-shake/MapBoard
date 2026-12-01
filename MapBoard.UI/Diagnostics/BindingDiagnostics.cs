using System;
using System.Diagnostics;
using System.IO;
using System.Text;

namespace MapBoard.UI.Diagnostics
{
    /// <summary>
    /// 数据绑定错误诊断。只有设置环境变量 <see cref="EnableVariable"/> 为 1 时才挂接，
    /// 默认零开销、不改变产品行为。
    /// 存在意义：WPF 的绑定失败默认没有任何出口，迁移 MVVM 时需要一份可脚本复跑的“绑定错误基数”，
    /// 口径见 docs/refactor/2026-12-B1-plan.md §2.4。
    /// </summary>
    internal static class BindingDiagnostics
    {
        public const string EnableVariable = "MAPBOARD_BINDING_DIAG";

        /// <summary>
        /// 明细行上限：绑定缺失往往是同一处刷屏，只留前若干条够定位，避免日志爆掉。
        /// </summary>
        private const int MaxDetailLines = 200;

        private static CountingTraceListener listener;

        /// <summary>
        /// 挂接绑定错误监听。<paramref name="logDirectory"/> 取程序的数据目录（与 MapBoard.log 同一层）。
        /// </summary>
        public static void Attach(string logDirectory)
        {
            if (listener != null
                || !string.Equals(Environment.GetEnvironmentVariable(EnableVariable), "1", StringComparison.Ordinal)
                || string.IsNullOrWhiteSpace(logDirectory))
            {
                return;
            }

            Directory.CreateDirectory(logDirectory);
            listener = new CountingTraceListener(Path.Combine(logDirectory, "binding-errors.log"));
            PresentationTraceSources.Refresh();
            // 只收 Warning 及以上：Information/Verbose 里混着大量正常的绑定过程输出
            PresentationTraceSources.DataBindingSource.Switch.Level = SourceLevels.Warning;
            PresentationTraceSources.DataBindingSource.Listeners.Add(listener);
            listener.WriteLine($"绑定诊断：已挂接（级别=Warning，明细上限={MaxDetailLines} 条）");
        }

        /// <summary>
        /// 摘除监听并写汇总行。汇总行格式被 scripts/collect-bindings.ps1 解析，改动需同步脚本。
        /// </summary>
        public static void Detach()
        {
            if (listener == null)
            {
                return;
            }

            PresentationTraceSources.DataBindingSource.Listeners.Remove(listener);
            listener.WriteSummary();
            listener.Flush();
            listener.Close();
            listener = null;
        }

        private sealed class CountingTraceListener : TraceListener
        {
            private readonly string path;
            private readonly object syncRoot = new object();
            private int detailLines;

            public CountingTraceListener(string path)
            {
                this.path = path;
                WarningCount = 0;
                ErrorCount = 0;
                // 每次采集都重新开始，避免上一轮的明细混进来
                File.WriteAllText(path, string.Empty, new UTF8Encoding(false));
            }

            public int WarningCount { get; private set; }

            public int ErrorCount { get; private set; }

            public override void TraceEvent(TraceEventCache eventCache, string source, TraceEventType eventType, int id, string message)
            {
                Record(eventType, message);
            }

            public override void TraceEvent(TraceEventCache eventCache, string source, TraceEventType eventType, int id, string format, params object[] args)
            {
                // WPF 的 AvTrace 会在没有占位符时把 args 传成 null，直接 string.Format 会抛
                // ArgumentNullException（第一版就因此让程序在启动时静默崩溃，见 B1 偏差记录）。
                Record(eventType, args == null || string.IsNullOrEmpty(format) ? format : string.Format(format, args));
            }

            public override void Write(string message)
            {
            }

            public override void WriteLine(string message)
            {
                Append(message);
            }

            public void WriteSummary()
            {
                // 汇总行不受明细条数上限约束：明细可能刷满 200 条，但汇总必须始终写出来，
                // 否则 collect-bindings.ps1 取不到数（第一版就是这么漏的）。
                lock (syncRoot)
                {
                    File.AppendAllText(path, $"绑定诊断汇总：Warning={WarningCount} Error={ErrorCount}" + Environment.NewLine, new UTF8Encoding(false));
                }
            }

            private void Record(TraceEventType eventType, string message)
            {
                if (string.IsNullOrEmpty(message))
                {
                    return;
                }

                // 计数与写明细放同一个锁里：监听器是在产生绑定的那条线程上同步回调的，
                // 后台线程更新绑定对象时会并发进来，锁外 ++ 会丢计数（而计数是后续批次判“绑定错误=0”的依据）。
                bool isError = eventType is TraceEventType.Error or TraceEventType.Critical;

                lock (syncRoot)
                {
                    if (isError)
                    {
                        ErrorCount++;
                    }
                    else
                    {
                        WarningCount++;
                    }

                    AppendLocked($"{DateTime.Now:HH:mm:ss.fff} [{eventType}] {message}");
                }
            }

            private void Append(string line)
            {
                lock (syncRoot)
                {
                    AppendLocked(line);
                }
            }

            private void AppendLocked(string line)
            {
                detailLines++;
                if (detailLines > MaxDetailLines)
                {
                    return;
                }

                File.AppendAllText(path, line + Environment.NewLine, new UTF8Encoding(false));
            }
        }
    }
}
