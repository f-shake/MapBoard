using MapBoard.Presentation.Diagnostics;
using Microsoft.Maui.Controls.Xaml.Diagnostics;
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Text;

namespace MapBoard.Diagnostics
{
    /// <summary>
    /// 采集 MAUI 的 XAML 绑定失败，按“本仓 / 第三方 / 未知”分类计数，并在启动与退出时输出汇总。
    /// </summary>
    /// <remarks>
    /// MAUI 的绑定失败只有 <see cref="BindingDiagnostics.BindingFailed"/> 这一个出口，而且它被
    /// <c>Microsoft.Maui.RuntimeFeature.EnableDiagnostics</c> 开关保护（默认关闭），所以“挂 TraceListener”
    /// 抓不到任何东西。验证构建要用 <c>-p:EnableDiagnostics=true</c>；开关没开时这里会明确写
    /// <c>diagnostics=off</c>，让验收脚本判失败，而不是误报 0。
    /// 事件回调必须吞掉自身异常：诊断代码再抛异常会打断绑定流程，比丢一条计数严重得多。
    /// </remarks>
    internal static class BindingFailureCollector
    {
        private const string LogTag = "MapBoardBindingDiag";
        private const string LogFileName = "binding-errors.log";
        private const int MaxDetails = 200;

        private static readonly object Sync = new object();
        private static readonly HashSet<string> Seen = new HashSet<string>();
        private static readonly List<string> Details = new List<string>();

        private static bool attached;
        private static bool diagnosticsEnabled;
        private static int ours;
        private static int external;
        private static int unknown;
        private static int dumpedDetails;

        /// <summary>
        /// 挂上采集器。重复调用无副作用。
        /// </summary>
        public static void Attach()
        {
            lock (Sync)
            {
                if (attached)
                {
                    return;
                }

                attached = true;
                diagnosticsEnabled = IsDiagnosticsEnabled();
                if (!diagnosticsEnabled)
                {
                    WriteLine("BINDING_SCOPE unavailable diagnostics=off");
                    return;
                }

                BindingDiagnostics.BindingFailed += OnBindingFailed;
                WriteLine("BINDING_SCOPE attached diagnostics=on");
            }
        }

        /// <summary>
        /// 输出当前汇总。scope 用来区分启动、核心流程、退出三段。
        /// </summary>
        public static void Dump(string scope)
        {
            string summary;
            string newDetails = null;

            lock (Sync)
            {
                if (!attached)
                {
                    return;
                }

                if (!diagnosticsEnabled)
                {
                    summary = $"BINDING_SCOPE {scope} unavailable diagnostics=off";
                }
                else
                {
                    summary = $"BINDING_SCOPE {scope} ours={ours} external={external} unknown={unknown}";

                    // 只把上次没写过的明细追加落盘，避免 startup/sleep 把同一批明细写两遍；
                    // 快照在锁内取，IO 放到锁外，别让写盘拖住绑定失败回调。
                    if (Details.Count > dumpedDetails)
                    {
                        StringBuilder builder = new StringBuilder();
                        for (int i = dumpedDetails; i < Details.Count; i++)
                        {
                            builder.AppendLine(Details[i]);
                        }

                        dumpedDetails = Details.Count;
                        newDetails = builder.ToString();
                    }
                }
            }

            WriteLine(summary);
            // 落盘放在 Dump：Attach 发生在 MAUI 容器建立之前，那时 FolderPaths 还不能用
            MauiLog.Write(LogFileName, summary);
            if (!string.IsNullOrEmpty(newDetails))
            {
                MauiLog.Write(LogFileName, newDetails);
            }
        }

        private static void OnBindingFailed(object sender, BindingBaseErrorEventArgs e)
        {
            try
            {
                BindingErrorEventArgs error = e as BindingErrorEventArgs;
                string sourceType = error?.Source?.GetType().FullName;
                string targetProperty = null;
                if (error?.TargetProperty is BindableProperty bindableProperty)
                {
                    targetProperty = bindableProperty.DeclaringType?.FullName + "." + bindableProperty.PropertyName;
                }

                string uri = null;
                try
                {
                    uri = e.XamlSourceInfo?.SourceUri?.ToString();
                }
                catch
                {
                    // 某些版本的 SourceInfo 取值会抛，取不到就当没有
                }

                BindingFailureInfo info = new BindingFailureInfo(
                    e.ErrorCode,
                    e.Message,
                    sourceType,
                    targetProperty,
                    uri);

                BindingFailureOwner owner = BindingFailureClassifier.Classify(info);

                lock (Sync)
                {
                    // 同一个失败会在布局/重绑时反复出现：按“类别 + 源文件 + 目标 + 消息”去重，
                    // 汇总只统计唯一失败数（否则 external 会被重绑刷到无法人工复核）。
                    string key = $"{e.ErrorCode}|{uri}|{targetProperty}|{e.Message}";
                    if (Seen.Add(key))
                    {
                        switch (owner)
                        {
                            case BindingFailureOwner.Ours:
                                ours++;
                                break;
                            case BindingFailureOwner.External:
                                external++;
                                break;
                            default:
                                unknown++;
                                break;
                        }

                        if (Details.Count < MaxDetails)
                        {
                            // 带上目标属性，否则只看到 “'{0}' cannot be converted to type '{1}'” 这种
                            // 未格式化的 MAUI 资源串，无法定位是哪一处 XAML 绑定
                            Details.Add($"[{owner}] {e.ErrorCode} {uri ?? "-"} target={targetProperty ?? "-"} :: {e.Message}");
                        }
                    }
                }
            }
            catch
            {
                // 诊断代码不能影响绑定流程
            }
        }

        private static bool IsDiagnosticsEnabled()
        {
            // MAUI 同时认两个名字：RuntimeFeature 的只读开关与 MSBuild 写入的配置项
            return IsSwitchOn("Microsoft.Maui.RuntimeFeature.EnableDiagnostics")
                || IsSwitchOn("Microsoft.Maui.RuntimeFeature.EnableMauiDiagnostics");
        }

        private static bool IsSwitchOn(string name)
            => AppContext.TryGetSwitch(name, out bool value) && value;

        private static void WriteLine(string line)
        {
            Debug.WriteLine(line);
#if ANDROID
            Android.Util.Log.Info(LogTag, line);
#endif
        }
    }
}
