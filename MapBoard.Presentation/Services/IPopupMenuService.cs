using MapBoard.Presentation.Models;
using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 弹出锚定在触发控件旁的菜单。
    /// </summary>
    /// <remarks>
    /// B10 从安卓端的静态扩展里抽出来：调用方只描述要显示什么、锚在哪，具体用哪种 Popup 实现由平台决定。
    /// 这样菜单的调用点不再直接依赖 CommunityToolkit.Maui，B11 把 View 迁到 ViewModel 时可以直接注入本接口。
    /// </remarks>
    public interface IPopupMenuService
    {
        /// <summary>
        /// 显示菜单并等待用户选择。
        /// </summary>
        /// <param name="request">菜单内容与锚点。</param>
        /// <returns>选中项的下标；点弹窗外、按返回键或没有菜单项时返回 -1。</returns>
        Task<int> ShowMenuAsync(PopupMenuRequest request);
    }
}
