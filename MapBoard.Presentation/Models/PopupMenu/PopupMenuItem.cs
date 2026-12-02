using System;

namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 弹出菜单里的一项。
    /// </summary>
    /// <remarks>
    /// B10 把它从安卓端的内嵌类型提到共享层：菜单项的文本、次行说明、禁用状态与调用方自用的
    /// <see cref="Tag"/> 都与平台无关，只有放在共享层，<c>IPopupMenuService</c> 的签名才不用引用 MAUI。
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
        /// 次行说明，可空。
        /// </summary>
        public string Detail { get; set; }

        /// <summary>
        /// 是否可点。禁用项仍然显示，只是变灰且不响应点击。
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
