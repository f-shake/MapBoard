using CommunityToolkit.Mvvm.ComponentModel;
using MapBoard.Presentation.Services;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 安卓端 ViewModel 的基类。
    /// </summary>
    /// <remarks>
    /// 不复用桌面的 <see cref="ViewModelBase"/>：它的 <c>Settings</c> 类型是桌面设置全集，
    /// 安卓设置只有十几项，混用会逼着移动端实现一堆用不到的成员。
    /// 除此之外的约定（<see cref="IsBusy"/>、<see cref="ErrorMessage"/>、<see cref="Validate"/>）保持一致。
    /// </remarks>
    public abstract class MobileViewModelBase : ObservableObject
    {
        private bool isBusy;

        private string errorMessage;

        /// <summary>
        /// 安卓设置。视图构造完 ViewModel 后用对象初始化器赋值。
        /// </summary>
        public IMobileSettingsService Settings { get; init; }

        /// <summary>
        /// 是否有正在进行的异步操作。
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
        /// 是否存在错误文案。
        /// </summary>
        public bool HasError => !string.IsNullOrEmpty(errorMessage);

        /// <summary>
        /// 点“确定”/“应用”之前调用的校验入口。返回 false 时原因已写入 <see cref="ErrorMessage"/>。
        /// </summary>
        public virtual bool Validate() => true;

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
        /// 记录错误文案，并在没有文案时给一句兜底提示。
        /// </summary>
        protected void SetError(string message, string fallback)
        {
            ErrorMessage = string.IsNullOrEmpty(message) ? fallback : message;
        }
    }
}
