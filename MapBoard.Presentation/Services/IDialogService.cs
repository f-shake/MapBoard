using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using MapBoard.Mapping.Model;
using MapBoard.Model;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 弹窗服务。ViewModel 只能通过它和用户对话，不得直接引用任何 WPF 类型。
    /// </summary>
    public interface IDialogService
    {
        /// <summary>
        /// 一条只有“确定”的提示。
        /// </summary>
        Task ShowInfoAsync(string title, string message = null);

        /// <summary>
        /// 错误提示（异常对象版，详情区显示完整堆栈）。
        /// </summary>
        Task ShowErrorAsync(Exception exception, string message = null);

        /// <summary>
        /// 错误提示（文本版）。
        /// </summary>
        Task ShowErrorAsync(string message, string detail = null, string title = "错误");

        /// <summary>
        /// 是/否询问。
        /// </summary>
        Task<bool> ShowYesNoAsync(string title, string message = null, string detail = null);

        /// <summary>
        /// 文本输入。用户取消时返回 null。
        /// </summary>
        Task<string> ShowInputAsync(string title, string defaultText = "", bool multiLines = false, int maxLines = 1);

        /// <summary>
        /// 整数输入。用户取消时返回 null。
        /// </summary>
        Task<int?> ShowIntInputAsync(string title, int? defaultValue = null);

        /// <summary>
        /// 小数输入。用户取消时返回 null。
        /// </summary>
        Task<double?> ShowDoubleInputAsync(string title, double? defaultValue = null);

        /// <summary>
        /// 单选列表。返回选中项下标。
        /// </summary>
        Task<int> ShowSelectItemAsync(string title, IEnumerable<SelectItemOption> items, string extraButtonText = null, Action extraButtonAction = null);

        /// <summary>
        /// 多选列表。用户取消时返回 null。
        /// </summary>
        Task<IReadOnlyList<CheckItemOption>> ShowCheckBoxAsync(string title, IEnumerable<CheckItemOption> items, bool needAtLeastOneCheck = false, string extraButtonText = null, Action extraButtonAction = null);

        /// <summary>
        /// 批量操作的错误汇总。集合为空时不弹窗。
        /// </summary>
        Task ShowErrorsAsync(string title, ICollection<ItemsOperationError> errors);

        /// <summary>
        /// 动作表：把一组动作列出来让用户点一个。用户取消时返回 -1。
        /// </summary>
        /// <remarks>
        /// B11 加的：安卓原生的 <c>DisplayActionSheet</c> 是平台 API，ViewModel 不能直接调；
        /// 桌面端用现有的选择项对话框实现，行为不变。
        /// </remarks>
        Task<int> ShowActionSheetAsync(string title, IReadOnlyList<string> options, string cancelText = "取消");

        /// <summary>
        /// 弹出 SQL 条件构造对话框。用户取消时返回 null，否则返回拼好的 WHERE 子句。
        /// </summary>
        Task<string> ShowQuerySqlBuilderAsync(IMapLayerInfo layer);
    }
}
