using MapBoard.Diagnostics;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Views
{
    /// <summary>
    /// 菜单入口：把触发控件的位置换算成页面坐标，再交给 <see cref="IPopupMenuService"/> 显示。
    /// </summary>
    /// <remarks>
    /// B10 之前这里是静态扩展一把抓：拼 ListView、反查视觉树找被点的行、直接调 <c>ShowPopupAsync</c>。
    /// 现在只剩“算锚点 + 调服务”，渲染在 <c>MauiPopupMenuService</c>，落点在共享层。
    /// 列表行菜单锚定整个列表控件（Q3=A），不再反查行；这样也去掉了对控件模板结构的依赖。
    /// </remarks>
    public static class PopupMenu
    {
        /// <summary>
        /// 在触发控件旁弹出菜单。
        /// </summary>
        /// <param name="view">触发控件，菜单贴着它的下边缘/右边缘显示。</param>
        /// <param name="items">菜单项；为空时直接返回 -1，不弹空菜单。</param>
        /// <param name="title">标题，可空。</param>
        /// <returns>选中项下标；取消为 -1。</returns>
        public static async Task<int> PopupMenuAsync(this View view, IEnumerable<PopupMenuItem> items, string title = null)
        {
            List<PopupMenuItem> list = items?.Where(p => p != null).ToList() ?? new List<PopupMenuItem>();
            if (list.Count == 0 || view == null)
            {
                return -1;
            }

            Page page = MainPage.Current;
            if (page == null)
            {
                MauiLog.Write("popup-errors.log", "打开菜单失败：主页面尚未创建");
                return -1;
            }

            IPopupMenuService service = App.Services?.GetService(typeof(IPopupMenuService)) as IPopupMenuService;
            if (service == null)
            {
                MauiLog.Write("popup-errors.log", "打开菜单失败：IPopupMenuService 未注册");
                return -1;
            }

            PopupMenuRequest request = new PopupMenuRequest
            {
                Items = list,
                Title = title,
                Anchor = GetPageRect(view, page),
                // 页面尚未完成布局时宽高可能是 -1，服务会回落到屏幕尺寸
                Screen = new PopupSize(page.Width, page.Height),
            };

            return await service.ShowMenuAsync(request);
        }

        /// <summary>
        /// 累加每一级父元素的 Bounds 与 Translation，得到控件相对页面左上角的矩形。
        /// </summary>
        /// <remarks>
        /// 这个算法不处理滚动容器里的内容偏移：滚动过的列表项会得到内容坐标而不是屏幕坐标。
        /// 当前所有菜单调用点都不在滚动容器内；将来若在滚动列表里加菜单，需要换成平台层的屏幕坐标。
        /// </remarks>
        private static PopupRect GetPageRect(VisualElement element, Page page)
        {
            double x = 0;
            double y = 0;
            VisualElement current = element;
            while (current != null && current != page)
            {
                x += current.Bounds.X + current.TranslationX;
                y += current.Bounds.Y + current.TranslationY;
                current = current.Parent as VisualElement;
            }

            return new PopupRect(
                x,
                y,
                Math.Max(0, element.Width),
                Math.Max(0, element.Height));
        }
    }
}
