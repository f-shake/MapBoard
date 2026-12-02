using CommunityToolkit.Mvvm.ComponentModel;
using MapBoard.Presentation.Services;
using System;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 所有 ViewModel 的基类，统一“忙碌”“错误文案”与“点确定前校验”的约定。
    /// </summary>
    /// <remarks>
    /// 视图侧只认两个契约：属性变化走 INotifyPropertyChanged（由 <see cref="ObservableObject"/> 提供）；
    /// 关窗前调用 <see cref="Validate"/>，返回 false 就把 <see cref="ErrorMessage"/> 显示出来并阻止关闭。
    /// </remarks>
    public abstract class ViewModelBase : ObservableObject
    {
        private bool isBusy;

        private string errorMessage;

        /// <summary>
        /// 设置。视图构造完 ViewModel 后用对象初始化器赋值（<c>new XxxViewModel(...) { Settings = settings }</c>）。
        /// </summary>
        /// <remarks>
        /// 用 <c>init</c> 而不是构造参数，是为了不动已有二十多个 ViewModel 的构造函数——
        /// 它们各自需要的上下文（图层集合、地图门面）本来就千差万别，为一个「人人都有」的设置项
        /// 去改所有签名不划算。XAML 绑的是 <c>{Binding Settings.SmoothScroll}</c> 这类路径，
        /// 没赋值时绑定静默失败（与以前的 x:Static 解析失败一样是空的，不会崩）。
        /// </remarks>
        public ISettingsService Settings { get; init; }

        /// <summary>
        /// 是否有正在进行的异步操作。视图可用它禁用按钮。
        /// </summary>
        public bool IsBusy
        {
            get => isBusy;
            protected set => SetProperty(ref isBusy, value);
        }

        /// <summary>
        /// 校验失败的原因；null 表示没有错误。
        /// </summary>
        public string ErrorMessage
        {
            get => errorMessage;
            protected set
            {
                if (SetProperty(ref errorMessage, value))
                {
                    OnPropertyChanged(nameof(HasError));
                }
            }
        }

        /// <summary>
        /// 是否存在错误文案（视图用它切换红字的可见性）。
        /// </summary>
        public bool HasError => !string.IsNullOrEmpty(errorMessage);

        /// <summary>
        /// 点“确定”之前调用的校验入口。
        /// </summary>
        /// <remarks>
        /// 只有“关窗前需要拦一下并给出文案”的对话框才在 `PrimaryButtonClick` 里调用它
        /// （目前是 Buffer / CopyAttributes / Smooth 三个）。
        /// 坐标转换、选图层、叠加分析这三个虽然也实现了校验并会写 `ErrorMessage`，但界面上没有红字区，
        /// 实际靠各自的 `IsPrimaryButtonEnabled` 绑定（`CanConfirm`/`HasSelectable`）兜住，当前无人调用 `Validate()`；
        /// SQL 构造与错误列表则恒返回 true。B8 接入这几个界面时要一并决定“要不要显示文案”。
        /// </remarks>
        /// <returns>true 表示可以关闭；false 表示应取消关闭，原因已写入 <see cref="ErrorMessage"/>。</returns>
        public abstract bool Validate();

        /// <summary>
        /// 清空错误文案。
        /// </summary>
        protected void ClearError()
        {
            ErrorMessage = null;
        }

        /// <summary>
        /// 记录错误文案。传 null 等价于清空。
        /// </summary>
        protected void SetError(string message)
        {
            ErrorMessage = message;
        }

        /// <summary>
        /// 记录错误文案，并在没有文案时给一句兜底提示，避免红字区出现空白。
        /// </summary>
        protected void SetError(string message, string fallback)
        {
            ErrorMessage = string.IsNullOrEmpty(message) ? fallback : message;
        }
    }
}
