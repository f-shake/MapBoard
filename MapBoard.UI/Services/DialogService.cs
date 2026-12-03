using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Query;
using MapBoard.UI.Dialog;
using MapBoard.Presentation.Services;
using MapBoard.Wpf.CommonDialog;
using iNKORE.UI.WPF.Modern.Controls;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.UI.Services
{
    /// <summary>
    /// <see cref="IDialogService"/> 的桌面实现：薄薄一层转调 <see cref="CommonDialog"/> 的静态方法。
    /// </summary>
    /// <remarks>
    /// 这层存在的意义是让 ViewModel 不引用 WPF；所有弹窗语义（串行队列、按钮文案）都保持原样。
    /// </remarks>
    public sealed class DialogService : IDialogService
    {
        private readonly ISettingsService settings;

        public DialogService(ISettingsService settings)
        {
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
        }
        public Task ShowInfoAsync(string title, string message = null)
        {
            return CommonDialog.ShowOkDialogAsync(title, message);
        }

        public Task ShowErrorAsync(Exception exception, string message = null)
        {
            return CommonDialog.ShowErrorDialogAsync(exception, message);
        }

        public Task ShowErrorAsync(string message, string detail = null, string title = "错误")
        {
            return CommonDialog.ShowErrorDialogAsync(message, detail, title);
        }

        public Task<bool> ShowYesNoAsync(string title, string message = null, string detail = null)
        {
            return CommonDialog.ShowYesNoDialogAsync(title, message, detail);
        }

        public Task<string> ShowInputAsync(string title, string defaultText = "", bool multiLines = false, int maxLines = 1)
        {
            return CommonDialog.ShowInputDialogAsync(title, defaultText, multiLines, maxLines);
        }

        public Task<int?> ShowIntInputAsync(string title, int? defaultValue = null)
        {
            return CommonDialog.ShowIntInputDialogAsync(title, defaultValue);
        }

        public Task<double?> ShowDoubleInputAsync(string title, double? defaultValue = null)
        {
            return CommonDialog.ShowDoubleInputDialogAsync(title, defaultValue);
        }

        public Task<int> ShowSelectItemAsync(string title, IEnumerable<SelectItemOption> items, string extraButtonText = null, Action extraButtonAction = null)
        {
            List<SelectDialogItem> dialogItems = items
                .Select(p => new SelectDialogItem(p.Title, p.Detail, p.SelectAction) { Tag = p.Tag })
                .ToList();
            return CommonDialog.ShowSelectItemDialogAsync(title, dialogItems, extraButtonText, extraButtonAction);
        }

        public async Task<IReadOnlyList<CheckItemOption>> ShowCheckBoxAsync(string title, IEnumerable<CheckItemOption> items, bool needAtLeastOneCheck = false, string extraButtonText = null, Action extraButtonAction = null)
        {
            List<CheckDialogItem> dialogItems = items
                .Select(p => new CheckDialogItem(p.Title, p.Detail, p.IsEnabled, p.IsChecked) { Tag = p.Tag })
                .ToList();
            IReadOnlyList<CheckDialogItem> result = await CommonDialog.ShowCheckBoxDialogAsync(
                title, dialogItems, needAtLeastOneCheck, extraButtonText, extraButtonAction);
            if (result == null)
            {
                return null;
            }
            return result
                .Select(p => new CheckItemOption(p.Title, p.Detail, p.IsEnabled, p.IsChecked, p.Tag))
                .ToList();
        }

        public Task ShowErrorsAsync(string title, ICollection<ItemsOperationError> errors)
        {
            return ItemsOperaionErrorsDialog.TryShowErrorsAsync(title, errors, settings);
        }

        /// <inheritdoc />
        /// <remarks>
        /// 桌面端没有“动作表”这个原生控件，直接复用选择项对话框：取消返回 -1，与安卓实现语义一致。
        /// </remarks>
        public Task<int> ShowActionSheetAsync(string title, IReadOnlyList<string> options, string cancelText = "取消")
        {
            if (options == null)
            {
                throw new ArgumentNullException(nameof(options));
            }
            List<SelectItemOption> items = options.Select(p => new SelectItemOption(p)).ToList();
            return ShowSelectItemAsync(title, items);
        }

        public async Task<string> ShowQuerySqlBuilderAsync(IMapLayerInfo layer)
        {
            if (layer == null)
            {
                throw new ArgumentNullException(nameof(layer));
            }
            QuerySqlBuilderDialog dialog = new QuerySqlBuilderDialog(layer);
            if (await dialog.ShowAsync() != ContentDialogResult.Primary)
            {
                return null;
            }
            return QuerySqlBuilder.Build(dialog.ViewModel.Items);
        }
    }
}

