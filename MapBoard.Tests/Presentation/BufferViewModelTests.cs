using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels;
using System.Collections.Generic;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// BufferViewModel：距离校验、结果计算，以及“校验失败不写配置”。
    /// </summary>
    public class BufferViewModelTests
    {
        private static BufferViewModel Create(FakeSettingsService settings = null, params double[] distances)
        {
            settings ??= new FakeSettingsService();
            settings.BufferDistances = distances.ToList();
            return new BufferViewModel(new MapLayerCollection(), settings);
        }

        [Fact]
        public void Defaults_MatchLegacyDialog()
        {
            BufferViewModel vm = Create(null, 10, 20);

            Assert.True(vm.Union);
            Assert.False(vm.ToNewLayer);
            Assert.Null(vm.TargetLayer);
            Assert.Empty(vm.PolygonLayers);
            Assert.Equal([10d, 20d], vm.DistanceWrappers.Select(p => p.Value));
        }

        [Fact]
        public void EmptyDistances_FailsWithRangeMessage()
        {
            BufferViewModel vm = Create(null);

            Assert.False(vm.Validate());
            Assert.Equal("距离超出范围", vm.ErrorMessage);
            Assert.True(vm.HasError);
        }

        [Theory]
        [InlineData(0)]
        [InlineData(-5)]
        public void NonPositiveDistance_FailsWithRangeMessage(double distance)
        {
            BufferViewModel vm = Create(null, distance);

            Assert.False(vm.Validate());
            Assert.Equal("距离超出范围", vm.ErrorMessage);
        }

        [Fact]
        public void DuplicateAdjacentDistances_FailsWithDuplicateMessage()
        {
            // 排序后相邻相等即拦下：输入顺序不同也应命中
            BufferViewModel vm = Create(null, 20, 10, 10);

            Assert.False(vm.Validate());
            Assert.Equal("存在相邻相同的距离", vm.ErrorMessage);
        }

        [Fact]
        public void MissingTargetLayer_FailsWhenNotCreatingNewLayer()
        {
            BufferViewModel vm = Create(null, 10);
            vm.ToNewLayer = false;

            Assert.False(vm.Validate());
            Assert.Equal("未指定目标图层", vm.ErrorMessage);
        }

        [Fact]
        public void MissingTargetLayer_IsAllowedWhenCreatingNewLayer()
        {
            BufferViewModel vm = Create(null, 10);
            vm.ToNewLayer = true;

            Assert.True(vm.Validate());
            Assert.Null(vm.ErrorMessage);
        }

        [Fact]
        public void ValidDistances_AreSortedAndCommitted()
        {
            FakeSettingsService settings = new FakeSettingsService();
            BufferViewModel vm = Create(settings, 30, 10, 20);
            vm.ToNewLayer = true;

            Assert.True(vm.Validate());

            Assert.Equal([10d, 20d, 30d], vm.Distances);
            Assert.Equal([10d, 20d, 30d], settings.CurrentBufferDistances);
            // 提交后列表也换成排序后的值，空行被丢弃
            Assert.Equal([10d, 20d, 30d], vm.DistanceWrappers.Select(p => p.Value));
            Assert.Null(vm.ErrorMessage);
        }

        [Fact]
        public void FailedValidation_DoesNotTouchSettings()
        {
            // B6 决策 D6：迁移前即使 args.Cancel = true，也照样把距离写进配置
            FakeSettingsService settings = new FakeSettingsService();
            BufferViewModel vm = Create(settings, 10, 20);
            vm.DistanceWrappers.Clear();

            Assert.False(vm.Validate());
            Assert.Equal([10d, 20d], settings.CurrentBufferDistances);
        }

        [Fact]
        public void NaNDistances_AreIgnored()
        {
            BufferViewModel vm = Create(null, 10);
            vm.ToNewLayer = true;
            vm.AddEmptyDistance();

            Assert.True(vm.Validate());
            Assert.Equal([10d], vm.Distances);
        }

        [Fact]
        public void AddEmptyDistance_AppendsNaNRrow()
        {
            BufferViewModel vm = Create(null, 10);

            vm.AddEmptyDistance();

            Assert.Equal(2, vm.DistanceWrappers.Count);
            Assert.True(double.IsNaN(vm.DistanceWrappers[1].Value));
        }

        [Fact]
        public void ErrorMessage_RaisesNotification()
        {
            BufferViewModel vm = Create(null);
            List<string> names = new List<string>();
            vm.PropertyChanged += (sender, e) => names.Add(e.PropertyName);

            vm.Validate();

            Assert.Contains(nameof(ViewModelBase.ErrorMessage), names);
            Assert.Contains(nameof(ViewModelBase.HasError), names);
        }
    }
}

