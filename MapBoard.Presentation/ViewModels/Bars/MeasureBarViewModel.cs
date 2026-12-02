using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Util;

namespace MapBoard.Presentation.ViewModels.Bars
{
    /// <summary>
    /// 测量条：绘制中且模式为测长/测面时展开，并随几何更新刷新数值。
    /// </summary>
    public class MeasureBarViewModel : BarViewModelBase
    {
        private string area;
        private string areaTitle;
        private string length;
        private string lengthTitle;

        public MeasureBarViewModel(IMapInteractionService interaction) : base(interaction)
        {
        }

        /// <summary>
        /// 面积值。
        /// </summary>
        public string Area
        {
            get => area;
            private set => SetProperty(ref area, value);
        }

        /// <summary>
        /// 面积标题。
        /// </summary>
        public string AreaTitle
        {
            get => areaTitle;
            private set => SetProperty(ref areaTitle, value);
        }

        /// <summary>
        /// 长度值。
        /// </summary>
        public string Length
        {
            get => length;
            private set => SetProperty(ref length, value);
        }

        /// <summary>
        /// 长度标题。
        /// </summary>
        public string LengthTitle
        {
            get => lengthTitle;
            private set => SetProperty(ref lengthTitle, value);
        }

        /// <inheritdoc />
        public override void Refresh(InteractionStateChangedEventArgs e)
        {
            if (e.Task == BoardTask.Draw
                && e.Mode is EditMode.MeasureLength or EditMode.MeasureArea)
            {
                if (e.Mode == EditMode.MeasureLength)
                {
                    LengthTitle = "长度：";
                    AreaTitle = "";
                    Length = "0米";
                    Area = "";
                }
                else
                {
                    LengthTitle = "周长：";
                    AreaTitle = "面积：";
                    Length = "0米";
                    Area = "0平方米";
                }
                SetOpen(true);
            }
            else
            {
                SetOpen(false);
            }
        }

        /// <summary>
        /// 几何变化时刷新长度与面积。只在展开时更新（与原实现一致）。
        /// </summary>
        public void UpdateGeometry(Geometry geometry)
        {
            if (!ShouldBeOpen)
            {
                return;
            }
            if (geometry is Polyline line)
            {
                double value = line.GetLength();
                Length = FormatLength(value);
            }
            else if (geometry is Polygon polygon)
            {
                double perimeter = polygon.GetLength();
                double value = polygon.GetArea();
                Length = FormatLength(perimeter);
                Area = value < 1_000_000 ? $"{value:0.000}平方米" : $"{value / 1_000_000:0.000}平方千米";
            }
            else
            {
                Length = "";
                Area = "";
            }
        }

        /// <summary>
        /// 取消测量。
        /// </summary>
        /// <remarks>
        /// 按钮文案是“完成”，但原实现调用的就是 Cancel：测量结果从不提交，这里保持原行为。
        /// </remarks>
        public void Cancel()
        {
            Interaction.Cancel();
        }

        private static string FormatLength(double value)
        {
            return value < 10000 ? $"{value:0.000}米" : $"{value / 1000:0.000}千米";
        }
    }
}
