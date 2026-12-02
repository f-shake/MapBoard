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
        public ItemsOperaionErrorsDialog(string title, ICollection<ItemsOperationError> errors)
        {
            ViewModel = new ItemsOperationErrorsViewModel(title, errors)
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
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
        /// <returns></returns>
        public async static Task TryShowErrorsAsync(string title, ICollection<ItemsOperationError> errors)
        {
            if (errors == null || errors.Count == 0)
            {
                return;
            }
            await new ItemsOperaionErrorsDialog(title, errors).ShowAsync();
        }
    }
}
