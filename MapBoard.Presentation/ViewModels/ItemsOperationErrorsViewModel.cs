using MapBoard.Model;
using System.Collections.Generic;

namespace MapBoard.Presentation.ViewModels
{
    /// <summary>
    /// 批量操作错误列表对话框的 ViewModel。
    /// </summary>
    public class ItemsOperationErrorsViewModel : ViewModelBase
    {
        public ItemsOperationErrorsViewModel(string title, ICollection<ItemsOperationError> errors)
        {
            Title = title;
            Errors = errors;
        }

        /// <summary>
        /// 对话框标题（由调用方按场景给）。
        /// </summary>
        public string Title { get; }

        /// <summary>
        /// 错误条目。
        /// </summary>
        public ICollection<ItemsOperationError> Errors { get; }

        /// <summary>
        /// 错误条数，界面上“共有 N 项发生错误”。
        /// </summary>
        public int Count => Errors?.Count ?? 0;

        public override bool Validate()
        {
            return true;
        }
    }
}
