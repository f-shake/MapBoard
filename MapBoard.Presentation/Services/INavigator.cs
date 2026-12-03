using System.Threading.Tasks;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 应用级导航。ViewModel 需要「换个主窗口」时只能走这里，不许自己 new 窗口。
    /// </summary>
    /// <remarks>
    /// 桌面端的实现在 桌面端工程的 Services 里：它要动 <c>Application.ShutdownMode</c>
    /// 与窗口集合，那些都是 WPF 的东西，不进共享层。安卓端将来给一个只切页面的实现。
    /// </remarks>
    public interface INavigator
    {
        /// <summary>
        /// 关掉当前主窗口（及其它窗口），按已保存的设置重建一个主窗口。
        /// </summary>
        /// <remarks>设置页的「应用并重启」用它：底图、坐标系、数据目录这些项改了之后必须重建地图。</remarks>
        Task RestartMainWindowAsync();

        /// <summary>
        /// 退出应用。
        /// </summary>
        /// <remarks>
        /// B11 加的：安卓端退出的正确做法是结束任务栈并杀掉进程（只 Finish 会留下“进程活着、Activity 没了”的状态），
        /// 那是平台知识，ViewModel 只表达“我要退出”。桌面端没有这个语义，实现直接抛 <see cref="System.NotSupportedException"/>。
        /// </remarks>
        Task ExitAsync();
    }
}
