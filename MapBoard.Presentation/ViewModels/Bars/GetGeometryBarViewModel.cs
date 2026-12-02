using MapBoard.Mapping;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;

namespace MapBoard.Presentation.ViewModels.Bars
{
    /// <summary>
    /// 获取图形条：绘制中且模式为“取几何”时展开。
    /// </summary>
    public class GetGeometryBarViewModel : BarViewModelBase
    {
        public GetGeometryBarViewModel(IMapInteractionService interaction) : base(interaction)
        {
        }

        /// <inheritdoc />
        public override void Refresh(InteractionStateChangedEventArgs e)
        {
            SetOpen(e.Task == BoardTask.Draw && e.Mode == EditMode.GetGeometry);
        }

        /// <summary>
        /// 结束并交回几何。
        /// </summary>
        public void Ok()
        {
            Interaction.StopAndSave();
        }

        /// <summary>
        /// 取消取几何。
        /// </summary>
        public void Cancel()
        {
            Interaction.Cancel();
        }
    }
}
