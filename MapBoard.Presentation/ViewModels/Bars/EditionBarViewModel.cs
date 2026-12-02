using MapBoard.Mapping;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;

namespace MapBoard.Presentation.ViewModels.Bars
{
    /// <summary>
    /// 编辑条。标题、提示与按钮可用性是 View 算好后写进来的（多部分几何的细节仍在 View）；
    /// 命令只走门面。
    /// </summary>
    public class EditionBarViewModel : BarViewModelBase
    {
        private string title;
        private string message;
        private bool canUndo;
        private bool canRedo;
        private bool canAddPart;
        private bool canRemovePart;
        private bool canDeleteSelectedVertex;

        public EditionBarViewModel(IMapInteractionService interaction) : base(interaction)
        {
        }

        /// <summary>
        /// 标题。
        /// </summary>
        public string Title
        {
            get => title;
            set => SetProperty(ref title, value);
        }

        /// <summary>
        /// 提示信息。
        /// </summary>
        public string Message
        {
            get => message;
            set => SetProperty(ref message, value);
        }

        /// <summary>
        /// 能否撤销。
        /// </summary>
        public bool CanUndo
        {
            get => canUndo;
            set => SetProperty(ref canUndo, value);
        }

        /// <summary>
        /// 能否重做。
        /// </summary>
        public bool CanRedo
        {
            get => canRedo;
            set => SetProperty(ref canRedo, value);
        }

        /// <summary>
        /// 能否增加一部分。
        /// </summary>
        public bool CanAddPart
        {
            get => canAddPart;
            set => SetProperty(ref canAddPart, value);
        }

        /// <summary>
        /// 能否移除一部分。
        /// </summary>
        public bool CanRemovePart
        {
            get => canRemovePart;
            set => SetProperty(ref canRemovePart, value);
        }

        /// <summary>
        /// 能否删除选中的结点。
        /// </summary>
        public bool CanDeleteSelectedVertex
        {
            get => canDeleteSelectedVertex;
            set => SetProperty(ref canDeleteSelectedVertex, value);
        }

        /// <inheritdoc />
        public override void Refresh(InteractionStateChangedEventArgs e)
        {
            SetOpen(e.Task == BoardTask.Draw && e.Mode is EditMode.Create or EditMode.Edit);
        }

        /// <summary>
        /// 结束并保存。
        /// </summary>
        public void Ok()
        {
            Interaction.StopAndSave();
        }

        /// <summary>
        /// 取消编辑。
        /// </summary>
        public void Cancel()
        {
            Interaction.Cancel();
        }

        /// <summary>
        /// 撤销。
        /// </summary>
        public void Undo()
        {
            Interaction.Undo();
        }

        /// <summary>
        /// 重做。
        /// </summary>
        public void Redo()
        {
            Interaction.Redo();
        }

        /// <summary>
        /// 删除选中的结点。
        /// </summary>
        public void DeleteSelectedVertex()
        {
            Interaction.DeleteSelectedVertex();
        }
    }
}
