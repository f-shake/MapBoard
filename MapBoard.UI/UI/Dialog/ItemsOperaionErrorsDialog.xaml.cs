using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 批量操作错误列表对话框。内容与标题由 <see cref="ItemsOperationErrorsViewModel"/> 提供。
    /// </summary>
    public partial class ItemsOperaionErrorsDialog : CommonDialog
    {
        public ItemsOperaionErrorsDialog(string title, ICollection<ItemsOperationError> errors, ISettingsService settings)
        {
            ViewModel = new ItemsOperationErrorsViewModel(title, errors)
            {
                Settings = settings ?? throw new System.ArgumentNullException(nameof(settings)),
            };
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public ItemsOperationErrorsViewModel ViewModel { get; }

        /// <summary>
        /// 有错误才弹出来。
        /// </summary>
        /// <param name="title"></param>
        /// <param name="errors"></param>
        /// <param name="settings">设置（对话框里的平滑滚动等按它取；必填，漏传会编译失败）</param>
        /// <returns></returns>
        public async static Task TryShowErrorsAsync(string title, ICollection<ItemsOperationError> errors, ISettingsService settings)
        {
            if (errors == null || errors.Count == 0)
            {
                return;
            }
            await new ItemsOperaionErrorsDialog(title, errors, settings).ShowAsync();
        }
    }
}
