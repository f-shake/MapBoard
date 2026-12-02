using MapBoard.Wpf.CommonDialog;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// “新增/导出到新图层”三个对话框的基类。
    /// </summary>
    /// <remarks>
    /// B8 把 <c>LayerName</c>/<c>Message</c>/<c>Url</c> 迁进了 <c>AddLayerViewModelBase</c>，
    /// 从未有读取点的 <c>AutoPopulateAll</c> 与 <c>Layers</c> 一并删除（图层集合改由各 VM 持有）。
    /// </remarks>
    public abstract class AddLayerDialogBase : CommonDialog
    {
    }
}
