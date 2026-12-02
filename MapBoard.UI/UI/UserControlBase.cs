using System.Windows.Controls;

namespace MapBoard.UI
{
    /// <summary>
    /// 用户控件基类。
    /// </summary>
    /// <remarks>
    /// B9 之前它在这里做两件事：把 <c>DataContext</c> 设成自身，并靠 PropertyChanged 织入让视图自己的属性可绑定。
    /// 视图全部迁到 ViewModel 之后两件事都没人用了——留着反而有害：
    /// 构造期先设一次 <c>DataContext = this</c>，会让 <c>InitializeComponent()</c> 里的绑定
    /// 先用错的 DataContext 解析一遍（B8 的扩展面板就是这么冒出一批绑定错误的）。
    /// </remarks>
    public abstract class UserControlBase : UserControl
    {
    }
}
