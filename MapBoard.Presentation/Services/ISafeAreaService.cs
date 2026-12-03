using MapBoard.Presentation.Models;
using System;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 当前窗口的安全区（dp）。
    /// </summary>
    /// <remarks>
    /// 由平台层的 insets 监听器写入，界面层与 ViewModel 只读；旋转、分屏、换机型都由系统给值。
    /// 之前这是一个静态类，B11 改成注入的实例服务，静态访问点因此消失。
    /// </remarks>
    public interface ISafeAreaService
    {
        /// <summary>
        /// 当前安全区。四边都可能非零（横屏挖孔会给左或右）。
        /// </summary>
        SafeAreaInsets Insets { get; }

        /// <summary>
        /// 安全区变化（旋转、分屏、手势/三键导航切换、挖孔位置变化）。
        /// </summary>
        event EventHandler<SafeAreaInsets> Changed;
    }
}
