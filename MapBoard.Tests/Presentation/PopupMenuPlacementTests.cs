using MapBoard.Presentation.Models;
using MapBoard.Presentation.Util;
using System;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B10：菜单定位算法。翻转、贴边、钳制这些分支最容易出错，全部用纯函数覆盖。
    /// </summary>
    public class PopupMenuPlacementTests
    {
        private static PopupMenuPlacementResult Calculate(
            PopupRect anchor,
            PopupSize screen,
            PopupSize menu,
            double margin = 8,
            double gap = 4)
            => PopupMenuPlacement.Calculate(anchor, screen, menu, margin, gap);

        [Fact]
        public void Calculate_EnoughSpaceBelow_PlacesMenuUnderAnchor()
        {
            var result = Calculate(new PopupRect(100, 100, 50, 40), new PopupSize(400, 800), new PopupSize(220, 200));

            Assert.Equal(100, result.X);
            Assert.Equal(144, result.Y);
            Assert.Equal(220, result.Width);
            Assert.Equal(200, result.Height);
            Assert.False(result.FlipAbove);
        }

        [Fact]
        public void Calculate_NearRightEdge_ShiftsMenuLeft()
        {
            var result = Calculate(new PopupRect(300, 100, 50, 40), new PopupSize(400, 800), new PopupSize(220, 200));

            Assert.Equal(172, result.X); // 400 - 8 - 220
            Assert.Equal(144, result.Y);
        }

        [Fact]
        public void Calculate_AnchorNearLeftEdge_ClampsToMargin()
        {
            var result = Calculate(new PopupRect(-20, 100, 50, 40), new PopupSize(400, 800), new PopupSize(220, 200));

            Assert.Equal(8, result.X);
        }

        [Fact]
        public void Calculate_NoSpaceBelowAndEnoughAbove_FlipsAboveAnchor()
        {
            var result = Calculate(new PopupRect(100, 700, 50, 40), new PopupSize(400, 800), new PopupSize(220, 200));

            Assert.Equal(496, result.Y); // 700 - 4 - 200
            Assert.True(result.FlipAbove);
        }

        [Fact]
        public void Calculate_NeitherSideFits_SticksToBottomMargin()
        {
            var result = Calculate(new PopupRect(100, 100, 50, 40), new PopupSize(400, 300), new PopupSize(220, 200));

            Assert.Equal(92, result.Y); // 300 - 8 - 200
            Assert.False(result.FlipAbove);
        }

        [Fact]
        public void Calculate_MenuTallerThanScreen_ClampsHeightToAvailableArea()
        {
            var result = Calculate(new PopupRect(10, 10, 10, 10), new PopupSize(400, 300), new PopupSize(220, 500));

            Assert.Equal(284, result.Height); // 300 - 2 * 8
            Assert.Equal(8, result.Y);
        }

        [Fact]
        public void Calculate_ExactlyTouchingBottomMargin_DoesNotFlip()
        {
            // 8 + 4 + 200 = 212，正好等于 300 - 8 - ... 的边界：不翻转
            var result = Calculate(new PopupRect(10, 8, 10, 200), new PopupSize(400, 300), new PopupSize(220, 80));

            Assert.Equal(212, result.Y);
            Assert.False(result.FlipAbove);
        }

        [Fact]
        public void Calculate_NonFiniteInputs_ReturnFiniteResultWithoutThrowing()
        {
            var result = Calculate(
                new PopupRect(double.NaN, double.PositiveInfinity, -10, double.NaN),
                new PopupSize(double.NaN, 800),
                new PopupSize(double.NaN, -5));

            Assert.True(double.IsFinite(result.X));
            Assert.True(double.IsFinite(result.Y));
            Assert.True(result.X >= 8);
            Assert.True(result.Width >= 0);
            Assert.True(result.Height >= 0);
        }

        [Fact]
        public void Calculate_ZeroSizedScreen_DoesNotThrow()
        {
            var result = Calculate(new PopupRect(0, 0, 10, 10), new PopupSize(0, 0), new PopupSize(100, 100));

            Assert.Equal(0, result.Width);
            Assert.Equal(0, result.Height);
        }

        [Theory]
        [InlineData(3, true, 168)] // 3 * 44 + 28 + 8
        [InlineData(2, false, 96)] // 2 * 44 + 8
        [InlineData(0, false, 8)] // 只有内边距
        [InlineData(-5, true, 36)] // 负数项按 0 算
        public void EstimateMenuSize_ComputesHeightFromRows(int itemCount, bool hasTitle, double expectedHeight)
        {
            var size = PopupMenuPlacement.EstimateMenuSize(itemCount, 0, hasTitle, 220, 44, 28, 4);

            Assert.Equal(220, size.Width);
            Assert.Equal(expectedHeight, size.Height);
        }

        [Fact]
        public void EstimateMenuSize_CountsDetailLines()
        {
            var size = PopupMenuPlacement.EstimateMenuSize(2, 1, false, 220, 44, 28, 4);

            Assert.Equal(114, size.Height); // 2 * 44 + 18 + 8
        }

        [Fact]
        public void Calculate_AnchorBelowScreen_ClampsMenuInsideScreen()
        {
            // 锚点在屏幕外时（滚动偏移/动画导致），翻转分支不能把菜单留在屏幕下方
            var result = Calculate(new PopupRect(100, 1000, 50, 40), new PopupSize(400, 800), new PopupSize(220, 200));

            Assert.True(result.Y + result.Height <= 800 - 8);
            Assert.True(result.Y >= 8);
        }

        [Fact]
        public void Calculate_MenuWiderThanScreen_ClampsWidthToAvailableArea()
        {
            var result = Calculate(new PopupRect(50, 100, 20, 20), new PopupSize(300, 800), new PopupSize(500, 100));

            Assert.Equal(284, result.Width); // 300 - 2 * 8
            Assert.Equal(8, result.X);
        }

        [Fact]
        public void Calculate_CustomMarginAndGap_AreApplied()
        {
            var result = Calculate(new PopupRect(100, 100, 50, 40), new PopupSize(400, 800), new PopupSize(220, 200), 20, 10);

            Assert.Equal(100, result.X);
            Assert.Equal(150, result.Y); // 100 + 40 + 10
        }
    }
}
