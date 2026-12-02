using System;
using System.Collections.Generic;

namespace MapBoard.Presentation.Models
{
    /// <summary>
    /// 一个矩形，单位是设备无关像素（DIP）。
    /// </summary>
    /// <param name="X">左边缘。</param>
    /// <param name="Y">上边缘。</param>
    /// <param name="Width">宽度。</param>
    /// <param name="Height">高度。</param>
    public readonly record struct PopupRect(double X, double Y, double Width, double Height);

    /// <summary>
    /// 一个尺寸，单位是设备无关像素（DIP）。
    /// </summary>
    public readonly record struct PopupSize(double Width, double Height);

    /// <summary>
    /// <see cref="MapBoard.Presentation.Util.PopupMenuPlacement.Calculate"/> 的结果。
    /// </summary>
    /// <param name="X">菜单卡片的左边缘（相对弹窗页）。</param>
    /// <param name="Y">菜单卡片的上边缘（相对弹窗页）。</param>
    /// <param name="Width">卡片宽度。</param>
    /// <param name="Height">卡片高度。</param>
    /// <param name="FlipAbove">是否因下方空间不足而翻到了锚点上方。</param>
    public readonly record struct PopupMenuPlacementResult(
        double X,
        double Y,
        double Width,
        double Height,
        bool FlipAbove);

    /// <summary>
    /// 弹出一个菜单所需的全部输入。共享层只描述“要显示什么、锚在哪”，怎么渲染由平台实现决定。
    /// </summary>
    public sealed class PopupMenuRequest
    {
        /// <summary>
        /// 菜单项。为空时实现应直接返回 -1，不弹空菜单。
        /// </summary>
        public IReadOnlyList<PopupMenuItem> Items { get; init; } = Array.Empty<PopupMenuItem>();

        /// <summary>
        /// 标题；null 表示不显示标题行。
        /// </summary>
        public string Title { get; init; }

        /// <summary>
        /// 触发控件的页面坐标。
        /// </summary>
        public PopupRect Anchor { get; init; }

        /// <summary>
        /// 页面可用区域，用来做翻转与贴边钳制。
        /// </summary>
        public PopupSize Screen { get; init; }

        /// <summary>
        /// 卡片距屏幕边缘的最小距离。
        /// </summary>
        public double Margin { get; init; } = 8;

        /// <summary>
        /// 卡片与锚点之间的间距。
        /// </summary>
        public double Gap { get; init; } = 4;

        /// <summary>
        /// 卡片最大宽度。
        /// </summary>
        public double MaxWidth { get; init; } = 220;

        /// <summary>
        /// 单行高度，用于测量失败时估算卡片高度。
        /// </summary>
        public double RowHeight { get; init; } = 44;

        /// <summary>
        /// 标题行高度。
        /// </summary>
        public double TitleHeight { get; init; } = 28;

        /// <summary>
        /// 卡片内边距。
        /// </summary>
        public double Padding { get; init; } = 4;
    }
}
