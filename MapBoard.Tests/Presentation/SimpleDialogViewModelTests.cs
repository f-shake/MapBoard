using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels;
using System.Collections.Generic;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 其余三个样板对话框的 ViewModel：只覆盖默认值、校验分支与通知。
    /// </summary>
    public class SimpleDialogViewModelTests
    {
        [Fact]
        public void CoordinateTransformation_DefaultsMatchLegacy()
        {
            CoordinateTransformationViewModel vm = new CoordinateTransformationViewModel();

            Assert.Equal(CoordinateSystem.GCJ02, vm.Source);
            Assert.Equal(CoordinateSystem.WGS84, vm.Target);
            Assert.True(vm.CanConfirm);
            Assert.Equal(3, vm.CoordinateSystems.Length);
        }

        [Fact]
        public void CoordinateTransformation_SamePairCannotConfirm()
        {
            CoordinateTransformationViewModel vm = new CoordinateTransformationViewModel();
            List<string> names = new List<string>();
            vm.PropertyChanged += (sender, e) => names.Add(e.PropertyName);

            vm.Target = CoordinateSystem.GCJ02;

            Assert.False(vm.CanConfirm);
            Assert.Contains(nameof(CoordinateTransformationViewModel.CanConfirm), names);
            Assert.False(vm.Validate());
            Assert.Equal("源和目标坐标系不能相同", vm.ErrorMessage);
        }

        [Fact]
        public void CoordinateTransformation_DifferentPairCanConfirm()
        {
            CoordinateTransformationViewModel vm = new CoordinateTransformationViewModel();
            vm.Target = CoordinateSystem.BD09;

            Assert.True(vm.CanConfirm);
            Assert.True(vm.Validate());
        }

        [Fact]
        public void Smooth_DefaultsMatchLegacy()
        {
            SmoothViewModel vm = new SmoothViewModel();

            Assert.Equal(10, vm.PointsPerSegment);
            Assert.Equal(1, vm.Level);
            Assert.Equal(1d, vm.MaxDeviation);
            Assert.True(vm.Simplify);
            Assert.False(vm.DeleteOldFeature);
            Assert.Equal(45d, vm.MinSmoothAngle);
            Assert.True(vm.Validate());
        }

        [Fact]
        public void Smooth_TooFewPoints_Fails()
        {
            SmoothViewModel vm = new SmoothViewModel { PointsPerSegment = 1 };

            Assert.False(vm.Validate());
            Assert.Equal("点数量过少", vm.ErrorMessage);
        }

        [Fact]
        public void Smooth_NonPositiveDeviation_FailsOnlyWhenSimplifying()
        {
            SmoothViewModel vm = new SmoothViewModel { MaxDeviation = 0, Simplify = true };
            Assert.False(vm.Validate());
            Assert.Equal("最小垂距不可小于等于0", vm.ErrorMessage);

            vm.Simplify = false;
            Assert.True(vm.Validate());
        }

        [Fact]
        public void Smooth_BothInvalid_LaterMessageWins()
        {
            // 迁移前是两条并列 if，后面的文案覆盖前面的；这里刻意保留同样的顺序
            SmoothViewModel vm = new SmoothViewModel { PointsPerSegment = 1, MaxDeviation = 0, Simplify = true };

            Assert.False(vm.Validate());
            Assert.Equal("最小垂距不可小于等于0", vm.ErrorMessage);
        }

        [Fact]
        public void SelectLayer_NoCandidate_ReportsNotSelectable()
        {
            SelectLayerViewModel vm = new SelectLayerViewModel(new MapLayerCollection(), p => true, false);

            Assert.False(vm.HasSelectable);
            Assert.Empty(vm.Layers);
            Assert.False(vm.Validate());
            Assert.Equal("没有可选择的图层", vm.ErrorMessage);
        }
    }
}
