using System.Collections.Generic;
using System.Threading.Tasks;
using MauiView = Microsoft.Maui.Controls.View;

namespace MapBoard.Services.Menus
{
    /// <summary>
    /// 弹出菜单。
    /// </summary>
    /// <remarks>
    /// 返回被选中项的下标，取消（点菜单外、返回键、用户没选）返回 -1。
    /// </remarks>
    public interface IMenuService
    {
        /// <param name="anchor">锚点控件；无标题菜单会贴在它下面弹出。</param>
        /// <param name="items">菜单项，顺序即显示顺序。</param>
        /// <param name="title">非空时改用带标题的对话框列表。</param>
        Task<int> ShowMenuAsync(MauiView anchor, IReadOnlyList<PopupMenuItem> items, string title = null);

        /// <summary>
        /// 收起还开着的原生菜单与列表对话框。Activity 销毁时调用，避免 WindowLeaked。
        /// </summary>
        void DismissAll();
    }
}
