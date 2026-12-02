using System;
using System.Linq;

namespace MapBoard.Presentation.Diagnostics
{
    /// <summary>
    /// 一条绑定失败属于谁。
    /// </summary>
    public enum BindingFailureOwner
    {
        /// <summary>本仓库的 XAML/类型。</summary>
        Ours,

        /// <summary>MAUI 自身或第三方控件库的模板内部绑定。</summary>
        External,

        /// <summary>信息不足，无法判定；验收时单列人工复核，不计入 ours。</summary>
        Unknown,
    }

    /// <summary>
    /// 采集到的一条绑定失败。字段来自 MAUI 的 <c>BindingBaseErrorEventArgs</c>，与 MAUI 类型解耦，便于单测。
    /// </summary>
    /// <param name="ErrorCode">错误类别，如 Binding、MultiBinding、AppThemeBinding。</param>
    /// <param name="Message">原始消息。</param>
    /// <param name="SourceType">绑定源对象类型的全名，可能为空。</param>
    /// <param name="TargetProperty">目标属性，形如 <c>Microsoft.Maui.Controls.Label.Text</c>，可能为空。</param>
    /// <param name="XamlUri">XAML 源文件路径，可能为空（Release 或 XamlC 下不一定保留）。</param>
    public readonly record struct BindingFailureInfo(
        string ErrorCode,
        string Message,
        string SourceType,
        string TargetProperty,
        string XamlUri);

    /// <summary>
    /// 判断一条绑定失败是不是我们自己写的绑定。
    /// </summary>
    /// <remarks>
    /// 验收只要求“ours = 0”：第三方模板（MAUI 的 ContentPresenter、UraniumUI、Esri Toolkit）在运行期
    /// 也会产生绑定失败，把它们算进来会让验收永远无法通过，所以必须先分类再计数。
    /// 判定顺序：类型证据（源对象 / 消息点名的类型 / 目标属性里的 MapBoard）→ XAML 源文件 →
    /// 源对象或消息点名的第三方类型 → 其余归 Unknown。
    /// 目标属性基本总是 Microsoft.Maui.Controls.*（我们自己的绑定也一样），因此**不拿它当 external 证据**；
    /// 读不到任何归属证据时落到 Unknown 而不是 External——未知项要人看，不能悄悄归到第三方。
    /// </remarks>
    public static class BindingFailureClassifier
    {
        private static readonly string[] ExternalTypePrefixes =
        {
            "Microsoft.",
            "CommunityToolkit.",
            "UraniumUI.",
            "Esri.",
        };

        private static readonly string[] ExternalUriMarkers =
        {
            "microsoft.maui",
            "communitytoolkit",
            "uraniumui",
            "esri.",
        };

        public static BindingFailureOwner Classify(BindingFailureInfo info)
        {
            BindingFailureOwner sourceOwner = ClassifyTypeName(info.SourceType);
            BindingFailureOwner messageOwner = ClassifyTypeName(ExtractOwnerTypeName(info.Message));
            BindingFailureOwner targetOwner = ClassifyTypeName(info.TargetProperty);

            // “我们的”证据优先于 XAML 源文件：第三方控件模板绑到我们的 ViewModel 时，
            // 缺的属性该由我们补，不能因为模板文件在第三方包里就判给 external。
            if (sourceOwner == BindingFailureOwner.Ours
                || messageOwner == BindingFailureOwner.Ours
                || targetOwner == BindingFailureOwner.Ours)
            {
                return BindingFailureOwner.Ours;
            }

            if (!string.IsNullOrWhiteSpace(info.XamlUri))
            {
                string uri = info.XamlUri.Replace('\\', '/');
                if (IsExternalUri(uri))
                {
                    return BindingFailureOwner.External;
                }

                if (IsOursUri(uri))
                {
                    return BindingFailureOwner.Ours;
                }
            }

            // 目标属性基本都是 Microsoft.Maui.Controls.*（我们写的绑定也一样），
            // 它不能作为 external 的证据；只有源对象或消息点名的类型才算。
            if (sourceOwner == BindingFailureOwner.External || messageOwner == BindingFailureOwner.External)
            {
                return BindingFailureOwner.External;
            }

            return BindingFailureOwner.Unknown;
        }

        private static bool IsOursUri(string uri)
        {
            if (!uri.EndsWith(".xaml", StringComparison.OrdinalIgnoreCase))
            {
                return false;
            }

            // XamlSourceInfo 可能是绝对路径、相对路径或 ms-appx 形式；只认本仓库工程的标志
            return uri.Contains("MapBoard", StringComparison.OrdinalIgnoreCase)
                || uri.Contains("/Views/", StringComparison.OrdinalIgnoreCase)
                || uri.StartsWith("Views/", StringComparison.OrdinalIgnoreCase)
                || uri.Contains("/Resources/", StringComparison.OrdinalIgnoreCase)
                || uri.StartsWith("Resources/", StringComparison.OrdinalIgnoreCase)
                || uri.EndsWith("/App.xaml", StringComparison.OrdinalIgnoreCase)
                || uri.Equals("App.xaml", StringComparison.OrdinalIgnoreCase);
        }

        private static bool IsExternalUri(string uri)
        {
            return ExternalUriMarkers.Any(marker => uri.Contains(marker, StringComparison.OrdinalIgnoreCase));
        }

        private static BindingFailureOwner ClassifyTypeName(string typeName)
        {
            if (string.IsNullOrWhiteSpace(typeName))
            {
                return BindingFailureOwner.Unknown;
            }

            if (typeName.StartsWith("MapBoard.", StringComparison.Ordinal)
                || typeName.Equals("MapBoard", StringComparison.Ordinal))
            {
                return BindingFailureOwner.Ours;
            }

            if (ExternalTypePrefixes.Any(prefix => typeName.StartsWith(prefix, StringComparison.Ordinal)))
            {
                return BindingFailureOwner.External;
            }

            return BindingFailureOwner.Unknown;
        }

        /// <summary>
        /// 从 “'Foo' property not found on 'X', target property: 'Y.Z'” 里取出 X。
        /// </summary>
        private static string ExtractOwnerTypeName(string message)
        {
            if (string.IsNullOrWhiteSpace(message))
            {
                return null;
            }

            const string marker = " on '";
            int start = message.IndexOf(marker, StringComparison.Ordinal);
            if (start < 0)
            {
                return null;
            }

            start += marker.Length;
            int end = message.IndexOf('\'', start);
            return end > start ? message.Substring(start, end - start) : null;
        }
    }
}
