using System;

namespace MapBoard.Services.Menus
{
    /// <summary>
    /// 弹出菜单里的一项。
    /// </summary>
    /// <remarks>
    /// B10.1 把菜单换成 Android 原生控件后，这份模型从共享层搬回安卓端：原生菜单需要平台控件做锚点，
    /// 契约已经不可能与平台无关，放在共享层只会让签名里出现一个没有实现的抽象。
    /// </remarks>
    public sealed class PopupMenuItem
    {
        public PopupMenuItem()
        {
        }

        public PopupMenuItem(string text)
        {
            Text = text;
        }

        /// <summary>
        /// 主文本。
        /// </summary>
        public string Text { get; set; }

        /// <summary>
        /// 次行说明。原生菜单不支持两行，这里保留字段以免以后再改契约。
        /// </summary>
        public string Detail { get; set; }

        /// <summary>
        /// 是否可点。仅在 <c>PopupMenu</c> 形式下生效（对话框列表无法单项禁用）。
        /// </summary>
        public bool IsEnabled { get; set; } = true;

        /// <summary>
        /// 调用方自用的附加数据，渲染层不读它。
        /// </summary>
        public object Tag { get; set; }

        /// <summary>
        /// 允许直接写字符串，调用点不用到处 new。
        /// </summary>
        public static implicit operator PopupMenuItem(string text) => new PopupMenuItem(text);
    }
}
