namespace MapBoard.Presentation.ViewModels.Common
{
    /// <summary>
    /// 侧栏面板 ViewModel 的基类。
    /// </summary>
    public abstract class PanelViewModelBase : ViewModelBase
    {
        protected PanelViewModelBase(bool supportsMapPicking)
        {
            SupportsMapPicking = supportsMapPicking;
        }

        /// <summary>
        /// 当前宿主是否支持“在地图上选点”。GPX 工具箱的视图没有编辑器，
        /// 面板据此隐藏需要选点的按钮（D4 裁决）。
        /// </summary>
        public bool SupportsMapPicking { get; }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
