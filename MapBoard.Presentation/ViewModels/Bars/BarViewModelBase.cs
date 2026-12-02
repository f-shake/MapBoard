using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using System;

namespace MapBoard.Presentation.ViewModels.Bars
{
    /// <summary>
    /// 条状操作面板 ViewModel 的基类。
    /// </summary>
    /// <remarks>
    /// 展开/收拢的动画仍在 View 里（<c>BarBase.Expand/Collapse</c>）；
    /// VM 只回答“现在该不该展开”，由 View 订阅 <see cref="OpenStateChanged"/> 去执行动画。
    /// </remarks>
    public abstract class BarViewModelBase : ViewModelBase
    {
        private bool shouldBeOpen;

        protected BarViewModelBase(IMapInteractionService interaction)
        {
            Interaction = interaction ?? throw new ArgumentNullException(nameof(interaction));
        }

        /// <summary>
        /// 地图交互门面。
        /// </summary>
        public IMapInteractionService Interaction { get; }

        /// <summary>
        /// 当前是否应该展开。
        /// </summary>
        public bool ShouldBeOpen
        {
            get => shouldBeOpen;
            private set => SetProperty(ref shouldBeOpen, value);
        }

        /// <summary>
        /// 展开状态发生变化，View 据此播放动画。
        /// </summary>
        public event EventHandler OpenStateChanged;

        /// <summary>
        /// 根据地图交互状态刷新自己。
        /// </summary>
        public abstract void Refresh(InteractionStateChangedEventArgs e);

        /// <inheritdoc />
        public override bool Validate() => true;

        /// <summary>
        /// 设置应该展开还是收拢。
        /// </summary>
        protected void SetOpen(bool open)
        {
            if (ShouldBeOpen == open)
            {
                return;
            }
            ShouldBeOpen = open;
            OpenStateChanged?.Invoke(this, EventArgs.Empty);
        }
    }
}
