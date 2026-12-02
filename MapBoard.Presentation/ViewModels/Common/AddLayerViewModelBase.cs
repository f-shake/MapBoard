namespace MapBoard.Presentation.ViewModels.Common
{
    /// <summary>
    /// “新增/导出到新图层”三个对话框的共同状态。
    /// </summary>
    /// <remarks>
    /// B6 时这些属性在 <c>AddLayerDialogBase</c> 上（靠 Fody 织入通知）；
    /// B8 迁进 ViewModel 后基类只保留 <c>Layers</c>。
    /// </remarks>
    public abstract class AddLayerViewModelBase : ViewModelBase
    {
        private string layerName;
        private string message;
        private string url;

        /// <summary>
        /// 新图层的名称。
        /// </summary>
        public string LayerName
        {
            get => layerName;
            set => SetProperty(ref layerName, value);
        }

        /// <summary>
        /// 校验失败或服务查询失败的提示。
        /// </summary>
        public string Message
        {
            get => message;
            set => SetProperty(ref message, value);
        }

        /// <summary>
        /// 服务链接（WMS/WMTS）。
        /// </summary>
        public string Url
        {
            get => url;
            set => SetProperty(ref url, value);
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
