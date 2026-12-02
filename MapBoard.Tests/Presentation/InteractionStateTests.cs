using MapBoard.Presentation.Models;
using System;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 交互门面的共享层类型：事件参数的空值语义、修饰键标志位、枚举取值。
    /// </summary>
    public class InteractionStateTests
    {
        [Fact]
        public void StateChangedArgs_NullSelections_BecomeEmptyNotNull()
        {
            InteractionStateChangedEventArgs args = new InteractionStateChangedEventArgs(
                MapBoard.Mapping.BoardTask.Ready, EditMode.None, false, false, false, null, null);

            Assert.NotNull(args.Selected);
            Assert.NotNull(args.Unselected);
            Assert.Empty(args.Selected);
            Assert.Empty(args.Unselected);
        }

        [Fact]
        public void StateChangedArgs_KeepsAllValues()
        {
            InteractionStateChangedEventArgs args = new InteractionStateChangedEventArgs(
                MapBoard.Mapping.BoardTask.Draw, EditMode.Create, true, false, true, null, null);

            Assert.Equal(MapBoard.Mapping.BoardTask.Draw, args.Task);
            Assert.Equal(EditMode.Create, args.Mode);
            Assert.True(args.CanUndo);
            Assert.False(args.CanRedo);
            Assert.True(args.HasSelectedVertex);
        }
        [Fact]
        public void EditModeAndDrawingTool_KeepDocumentedOrder()
        {
            // 这两个枚举与界面层一一对应，顺序一旦改动，映射就会错位
            Assert.Equal(0, (int)EditMode.None);
            Assert.Equal(1, (int)EditMode.Create);
            Assert.Equal(2, (int)EditMode.Edit);
            Assert.Equal(3, (int)EditMode.GetGeometry);
            Assert.Equal(4, (int)EditMode.MeasureLength);
            Assert.Equal(5, (int)EditMode.MeasureArea);

            Assert.Equal(0, (int)MapDrawingTool.Vertex);
            Assert.Equal(6, Enum.GetValues(typeof(MapDrawingTool)).Length);
        }

        [Fact]
        public void GeometryUpdatedEventArgs_CarriesGeometry()
        {
            GeometryUpdatedEventArgs args = new GeometryUpdatedEventArgs(null);

            Assert.Null(args.Geometry);
        }
    }
}
