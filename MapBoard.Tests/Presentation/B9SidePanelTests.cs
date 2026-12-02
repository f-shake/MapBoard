using MapBoard.Model;
using MapBoard.Presentation.Util;
using MapBoard.Presentation.ViewModels.Panels;
using System;
using System.Collections.Generic;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B9 工作包 G：侧栏比例尺计算的边界（D25 的计算部分）与 ViewModel 契约（D47、增量合并）。
    /// </summary>
    public class B9SidePanelTests
    {
        /// <summary>
        /// 造一个带假设置的侧栏 ViewModel。设置赋值两次：构造参数用于计算，
        /// <see cref="SidePanelViewModel.Settings"/> 供 XAML 绑定（与视图里的写法一致）。
        /// </summary>
        private static SidePanelViewModel CreateViewModel(double maxScale = 100)
        {
            var settings = new FakeSettingsService { MaxScale = maxScale };
            return new SidePanelViewModel(settings) { Settings = settings };
        }

        [Theory]
        [InlineData(102400d, 100d, 50d)] // maxScale/mapScale = 1/1024
        [InlineData(100d, 100d, 100d)] // 正好处在最大比例尺
        [InlineData(0d, 100d, 0d)]
        [InlineData(-5d, 100d, 0d)]
        [InlineData(double.NaN, 100d, 0d)]
        [InlineData(100d, 0d, 0d)] // maxScale 非法时不能炸
        [InlineData(100d, -1d, 0d)]
        public void ComputeLevel_ReturnsSafeClampedLevel(double mapScale, double maxScale, double expected)
        {
            Assert.Equal(expected, MapScaleCalculator.ComputeLevel(mapScale, maxScale), 6);
        }

        [Fact]
        public void ComputeLevel_TinyScale_ClampedToHundred()
        {
            // maxScale/mapScale = 1e5 → 层级约 183%，必须被钳到 100（D47 的上限）
            Assert.Equal(100d, MapScaleCalculator.ComputeLevel(0.001, 100), 6);
        }

        [Fact]
        public void Compute_TinyScale_ClampsLevelAndText()
        {
            var info = MapScaleCalculator.Compute(0.001, 100, 2, 120, 30d);

            Assert.Equal(100d, info.Level, 6);
            Assert.Equal("100%", info.LevelText);
        }

        [Fact]
        public void FormatScale_UsesWanAboveTenThousand()
        {
            Assert.Equal("1.23万", MapScaleCalculator.FormatScale(12345));
            Assert.Equal("5000", MapScaleCalculator.FormatScale(5000));
        }

        [Theory]
        [InlineData(0d)]
        [InlineData(25d)]
        [InlineData(50d)]
        [InlineData(85d)]
        [InlineData(100d)]
        public void ComputeTargetScale_IsInverseOfComputeLevel(double level)
        {
            double target = MapScaleCalculator.ComputeTargetScale(level, 100);
            double actual = MapScaleCalculator.ComputeLevel(target, 100);

            Assert.InRange(Math.Abs(actual - level), 0d, 1e-6);
        }

        [Fact]
        public void UpdateScale_WritesScaleBarAndLevel()
        {
            SidePanelViewModel vm = CreateViewModel();

            vm.UpdateScale(new MapScaleInputs(102400, 2, 120, 30d, 120d, false));

            Assert.Equal("10.24万", vm.Scale);
            Assert.Equal("207.85m", vm.ScaleBarLength);
            Assert.Equal("50%", vm.ScaleLevel);
            Assert.Equal("30.000000", vm.Latitude);
            Assert.Equal("120.000000", vm.Longitude);
            Assert.Equal(50d, vm.MapScalePercent, 6);
        }

        [Fact]
        public void UpdateScale_SliderHovered_DoesNotOverwriteMapScalePercent()
        {
            SidePanelViewModel vm = CreateViewModel();
            vm.MapScalePercent = 20;

            // 滑块被鼠标压住：用户位置优先，视角变化不能把它拉走
            vm.UpdateScale(new MapScaleInputs(102400, 2, 120, null, null, true));
            Assert.Equal(20d, vm.MapScalePercent);

            // 鼠标离开后恢复回写
            vm.UpdateScale(new MapScaleInputs(102400, 2, 120, null, null, false));
            Assert.Equal(50d, vm.MapScalePercent, 6);
        }

        [Fact]
        public void MapScalePercent_Set_RequestsScaleOnce()
        {
            SidePanelViewModel vm = CreateViewModel();
            var requests = new List<ScaleRequestedEventArgs>();
            vm.ScaleRequested += (s, e) => requests.Add(e);

            vm.MapScalePercent = 50;

            ScaleRequestedEventArgs request = Assert.Single(requests);
            Assert.Equal(100d / Math.Pow(2, 50d / 5 - 20), request.TargetScale, 6);
            Assert.Equal(50d, vm.MapScalePercent);
        }

        [Fact]
        public void MapScalePercent_NaN_IgnoredWithoutRequest()
        {
            SidePanelViewModel vm = CreateViewModel();
            int requestCount = 0;
            vm.ScaleRequested += (s, e) => requestCount++;

            vm.MapScalePercent = double.NaN;

            Assert.Equal(0, requestCount);
            Assert.Equal(0d, vm.MapScalePercent);
        }

        [Fact]
        public void MapScalePercent_AboveHundred_ClampedToHundred()
        {
            SidePanelViewModel vm = CreateViewModel();
            ScaleRequestedEventArgs request = null;
            vm.ScaleRequested += (s, e) => request = e;

            vm.MapScalePercent = 150;

            Assert.Equal(100d, vm.MapScalePercent);
            Assert.NotNull(request);
            // 100 / 2^(100/5-20) = 100 / 2^0 = 100，即钳到上限后回到最大比例尺
            Assert.Equal(100d, request.TargetScale, 6);
        }

        [Fact]
        public void PanMode_Set_RaisesRequestOnlyWhenChanged()
        {
            SidePanelViewModel vm = CreateViewModel();
            var modes = new List<int>();
            vm.AutoPanModeRequested += (s, e) => modes.Add(e);

            vm.PanMode = 2;
            vm.PanMode = 2;
            vm.PanMode = 1;

            Assert.Equal(new[] { 2, 1 }, modes);
        }

        [Fact]
        public void ApplyLocationProperties_MergesInPlaceAndKeepsOrder()
        {
            SidePanelViewModel vm = CreateViewModel();
            vm.ApplyLocationProperties(new[] { ("经度", "120"), ("纬度", "30") });
            PropertyNameValue latitudeItem = vm.LocationProperties[1];
            Assert.Equal(new[] { "经度", "纬度" }, vm.LocationProperties.Select(p => p.Name));

            // 纬度同名更新、经度消失、指向新增
            vm.ApplyLocationProperties(new[] { ("纬度", "31"), ("指向", "90") });

            Assert.Equal(new[] { "纬度", "指向" }, vm.LocationProperties.Select(p => p.Name));
            Assert.Same(latitudeItem, vm.LocationProperties[0]); // 同名是原地更新，不是重建
            Assert.Equal("31", vm.LocationProperties[0].Value);
        }

        [Fact]
        public void PropertyNameValue_ValueChange_RaisesPropertyChanged()
        {
            var item = new PropertyNameValue("纬度", "30");
            string changedProperty = null;
            item.PropertyChanged += (s, e) => changedProperty = e.PropertyName;

            item.Value = "31";

            Assert.Equal(nameof(PropertyNameValue.Value), changedProperty);
            Assert.Equal("31", item.Value);
        }
    }
}
