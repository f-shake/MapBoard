namespace MapBoard.Views.Hosting
{
    /// <summary>
    /// 原生对话框的外观与行为选项。
    /// </summary>
    /// <remarks>
    /// 标题栏与底部按钮由宿主画（系统样式），内容视图只提供正文——这样各弹窗不用再各自复制
    /// 一套“标题 + 关闭 + 取消/应用”的模板，改动也只落在一处。
    /// </remarks>
    public sealed class DialogOptions
    {
        /// <summary>
        /// 标题；为空时不显示标题栏。
        /// </summary>
        public string Title { get; init; }

        /// <summary>
        /// 是否允许通过返回键或点外部取消。
        /// </summary>
        public bool Cancelable { get; init; } = true;

        /// <summary>
        /// 主按钮文案；为 null 时不显示主按钮。
        /// </summary>
        public string PrimaryText { get; init; } = "应用";

        /// <summary>
        /// 次按钮文案；为 null 时不显示次按钮。
        /// </summary>
        public string SecondaryText { get; init; } = "取消";

        /// <summary>
        /// 非全屏时的最大宽度（dp），默认由平台侧取 720。
        /// </summary>
        public double? MaxWidth { get; init; }

        /// <summary>
        /// 是否占满可用区域（属性表这类需要整屏的弹窗用）。
        /// </summary>
        public bool FullScreen { get; init; }
    }
}
