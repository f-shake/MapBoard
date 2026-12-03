using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Page = Microsoft.Maui.Controls.Page;

namespace MapBoard.Services
{
    /// <summary>
    /// <see cref="IDialogService"/> 的安卓实现：转发到 MAUI 的系统提示框与动作表。
    /// </summary>
    /// <remarks>
    /// 移动端没有桌面那套 <c>CommonDialog</c>，提示一律用系统 AlertDialog（通过 <see cref="Page.DisplayAlert(string, string, string)"/>），
    /// 动作表用系统的 ActionSheet。桌面独有的输入类弹窗（整数/小数/多选/SQL 构造）在本端没有调用点，
    /// 这里明确抛出不支持，避免以后有人调用时得到“静默什么都不发生”。
    /// 视图侧只做转调，不持有页面；当前页面从窗口集合取，避免再引入一个静态页面引用。
    /// </remarks>
    public sealed class DialogService : IDialogService
    {
        /// <inheritdoc />
        public Task ShowInfoAsync(string title, string message = null)
        {
            return GetPage().DisplayAlert(title, message, "确定");
        }

        /// <inheritdoc />
        public Task ShowErrorAsync(Exception exception, string message = null)
        {
            if (exception == null)
            {
                throw new ArgumentNullException(nameof(exception));
            }
            string text = string.IsNullOrEmpty(message) ? exception.Message : $"{message}{Environment.NewLine}{Environment.NewLine}{exception.Message}";
            return GetPage().DisplayAlert("错误", text, "确定");
        }

        /// <inheritdoc />
        public Task ShowErrorAsync(string message, string detail = null, string title = "错误")
        {
            string text = string.IsNullOrEmpty(detail) ? message : $"{message}{Environment.NewLine}{Environment.NewLine}{detail}";
            return GetPage().DisplayAlert(title, text, "确定");
        }

        /// <inheritdoc />
        public Task<bool> ShowYesNoAsync(string title, string message = null, string detail = null)
        {
            string text = string.IsNullOrEmpty(detail) ? message : $"{message}{Environment.NewLine}{Environment.NewLine}{detail}";
            return GetPage().DisplayAlert(title, text, "是", "否");
        }

        /// <inheritdoc />
        /// <remarks>
        /// 移动端的系统输入框不支持多行，<paramref name="multiLines"/> 与 <paramref name="maxLines"/> 在本端被忽略。
        /// </remarks>
        public Task<string> ShowInputAsync(string title, string defaultText = "", bool multiLines = false, int maxLines = 1)
        {
            return GetPage().DisplayPromptAsync(title, null, "确定", "取消", initialValue: defaultText);
        }

        /// <inheritdoc />
        public async Task<int?> ShowIntInputAsync(string title, int? defaultValue = null)
        {
            string text = await GetPage().DisplayPromptAsync(title, null, "确定", "取消",
                initialValue: defaultValue?.ToString() ?? string.Empty, keyboard: Microsoft.Maui.Keyboard.Numeric);
            if (text == null)
            {
                return null;
            }
            if (int.TryParse(text.Trim(), out int value))
            {
                return value;
            }
            await ShowErrorAsync("请输入一个整数");
            return null;
        }

        /// <inheritdoc />
        public async Task<double?> ShowDoubleInputAsync(string title, double? defaultValue = null)
        {
            string text = await GetPage().DisplayPromptAsync(title, null, "确定", "取消",
                initialValue: defaultValue?.ToString() ?? string.Empty, keyboard: Microsoft.Maui.Keyboard.Numeric);
            if (text == null)
            {
                return null;
            }
            if (double.TryParse(text.Trim(), out double value))
            {
                return value;
            }
            await ShowErrorAsync("请输入一个数字");
            return null;
        }

        /// <inheritdoc />
        public async Task<int> ShowSelectItemAsync(string title, IEnumerable<SelectItemOption> items, string extraButtonText = null, Action extraButtonAction = null)
        {
            if (items == null)
            {
                throw new ArgumentNullException(nameof(items));
            }
            string[] titles = items.Select(p => p.Title).ToArray();
            return await ShowActionSheetAsync(title, titles);
        }

        /// <inheritdoc />
        /// <remarks>安卓端没有多选列表的调用点，也未实现对应原生控件。</remarks>
        public Task<IReadOnlyList<CheckItemOption>> ShowCheckBoxAsync(string title, IEnumerable<CheckItemOption> items, bool needAtLeastOneCheck = false, string extraButtonText = null, Action extraButtonAction = null)
        {
            throw new NotSupportedException("安卓端未实现多选列表弹窗");
        }

        /// <inheritdoc />
        public async Task ShowErrorsAsync(string title, ICollection<ItemsOperationError> errors)
        {
            if (errors == null || errors.Count == 0)
            {
                return;
            }
            string text = string.Join(Environment.NewLine, errors.Select(p => $"{p.Name}：{p.ErrorMessage}"));
            await ShowErrorAsync(text, null, title);
        }

        /// <inheritdoc />
        /// <remarks>安卓端的查询条件是原生界面，不走这个桌面专用的 SQL 构造对话框。</remarks>
        public Task<string> ShowQuerySqlBuilderAsync(IMapLayerInfo layer)
        {
            throw new NotSupportedException("安卓端未实现 SQL 构造对话框");
        }

        /// <inheritdoc />
        public async Task<int> ShowActionSheetAsync(string title, IReadOnlyList<string> options, string cancelText = "取消")
        {
            if (options == null || options.Count == 0)
            {
                return -1;
            }
            string[] buttons = options.ToArray();
            string result = await GetPage().DisplayActionSheet(title, cancelText, null, buttons);
            if (string.IsNullOrEmpty(result) || result == cancelText)
            {
                return -1;
            }
            for (int i = 0; i < buttons.Length; i++)
            {
                if (buttons[i] == result)
                {
                    return i;
                }
            }
            return -1;
        }

        private static Page GetPage()
        {
            Page page = Microsoft.Maui.Controls.Application.Current?.Windows?.FirstOrDefault()?.Page;
            if (page == null)
            {
                throw new InvalidOperationException("当前没有可用于显示提示的页面");
            }
            return page;
        }
    }
}
