using MapBoard.Presentation.Models;
using System;

namespace MapBoard.Presentation.Util
{
    /// <summary>
    /// 菜单卡片的落点计算：默认贴在锚点下方并与锚点左对齐，空间不够时向上翻、再不够就贴边。
    /// </summary>
    /// <remarks>
    /// 纯数学，不引用 MAUI，也不碰控件；这样翻转/钳制这些最容易出错的边界可以在单测里直接覆盖。
    /// 单位是设备无关像素，调用方负责把像素换算成 DIP。
    /// </remarks>
    public static class PopupMenuPlacement
    {
        /// <summary>
        /// 计算菜单卡片的落点与最终尺寸。
        /// </summary>
        /// <param name="anchor">触发控件的矩形。</param>
        /// <param name="screen">页面可用区域。</param>
        /// <param name="menu">菜单的期望尺寸（实测或估算）。</param>
        /// <param name="margin">距屏幕边缘的最小距离。</param>
        /// <param name="gap">卡片与锚点的间距。</param>
        public static PopupMenuPlacementResult Calculate(
            PopupRect anchor,
            PopupSize screen,
            PopupSize menu,
            double margin,
            double gap)
        {
            double screenWidth = Sanitize(screen.Width);
            double screenHeight = Sanitize(screen.Height);
            margin = Math.Max(0, Sanitize(margin));
            gap = Math.Max(0, Sanitize(gap));

            // 屏比两张 margin 还窄时，可用区域按 0 算，下面的钳制会把它压到 margin 上
            double availableWidth = Math.Max(0, screenWidth - 2 * margin);
            double availableHeight = Math.Max(0, screenHeight - 2 * margin);
            double width = Math.Min(Sanitize(menu.Width), availableWidth);
            double height = Math.Min(Sanitize(menu.Height), availableHeight);

            double x = Sanitize(anchor.X);
            double y = Sanitize(anchor.Y) + Sanitize(anchor.Height) + gap;
            bool flipAbove = false;

            // 下方放不下时先尝试整体翻到锚点上方；上方也放不下就贴着下边缘，
            // 卡片自身限高并滚动（宁可盖住锚点，也不让菜单跑出屏幕）
            if (y + height > screenHeight - margin)
            {
                double above = Sanitize(anchor.Y) - gap - height;
                if (above >= margin)
                {
                    y = above;
                    flipAbove = true;
                }
                else
                {
                    y = Math.Max(margin, screenHeight - margin - height);
                }
            }

            // 右边界放不下时左移；左边界仍有最小 margin
            if (x + width > screenWidth - margin)
            {
                x = screenWidth - margin - width;
            }
            x = Math.Max(margin, x);

            // 锚点本身可能在屏幕外（滚动偏移算错、控件被动画移出），
            // 所以翻转分支之后还要统一钳上界，保证菜单整体不越出屏幕
            y = Math.Max(margin, y);
            y = Math.Min(y, Math.Max(margin, screenHeight - margin - height));

            return new PopupMenuPlacementResult(x, y, width, height, flipAbove);
        }

        /// <summary>
        /// 明细行（<see cref="PopupMenuItem.Detail"/>）的估算高度：比主行矮，但确实会多占一行。
        /// </summary>
        public const double DetailLineHeight = 18;

        /// <summary>
        /// 测量拿不到有效尺寸时的兜底估算：标题行 + 每项一行 + 明细行 + 上下内边距。
        /// </summary>
        /// <param name="itemCount">菜单项数量。</param>
        /// <param name="detailCount">带次行说明的项数。</param>
        /// <param name="hasTitle">是否显示标题。</param>
        /// <param name="maxWidth">卡片最大宽度。</param>
        /// <param name="rowHeight">单行高度。</param>
        /// <param name="titleHeight">标题行高度。</param>
        /// <param name="padding">卡片内边距。</param>
        public static PopupSize EstimateMenuSize(
            int itemCount,
            int detailCount,
            bool hasTitle,
            double maxWidth,
            double rowHeight,
            double titleHeight,
            double padding)
        {
            double rows = Math.Max(0, itemCount) * Math.Max(0, Sanitize(rowHeight));
            double details = Math.Max(0, detailCount) * DetailLineHeight;
            double title = hasTitle ? Math.Max(0, Sanitize(titleHeight)) : 0;
            double verticalPadding = 2 * Math.Max(0, Sanitize(padding));
            return new PopupSize(Math.Max(0, Sanitize(maxWidth)), rows + details + title + verticalPadding);
        }

        /// <summary>
        /// 把 NaN / 无穷大 / 负数统一压成 0，避免它们污染后面的比较与钳制。
        /// </summary>
        private static double Sanitize(double value) => double.IsFinite(value) && value > 0 ? value : 0;
    }
}
