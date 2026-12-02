using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using System;
using System.Collections.Generic;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B9 底图列表面板 ViewModel 的契约与 D74 相关的列表行为。
    /// </summary>
    public class B9BaseLayersPanelTests
    {
        private static FakeSettingsService CreateSettings(bool firstEnabled = true, bool secondEnabled = false)
        {
            return new FakeSettingsService
            {
                BaseLayers = new List<BaseLayerInfo>
                {
                    new BaseLayerInfo(BaseLayerType.WebTiledLayer, "https://example.com/a/{z}/{x}/{y}") { Name = "甲", Enable = firstEnabled },
                    new BaseLayerInfo(BaseLayerType.RasterLayer, "C:\\a.jpg") { Name = "乙", Enable = secondEnabled },
                },
            };
        }

        private static BaseLayersPanelViewModel CreateViewModel(ISettingsService settings, FakeBaseLayerService service = null)
        {
            return new BaseLayersPanelViewModel(service ?? new FakeBaseLayerService())
            {
                Settings = settings,
            };
        }

        [Fact]
        public void BaseLayers_FullMode_ContainsAllConfiguredLayers()
        {
            FakeSettingsService settings = CreateSettings();
            BaseLayersPanelViewModel vm = CreateViewModel(settings);

            Assert.Equal(2, vm.BaseLayers.Count);
            Assert.Same(settings.BaseLayers[0], vm.BaseLayers[0]);
            Assert.Same(settings.BaseLayers[1], vm.BaseLayers[1]);
        }

        [Fact]
        public void BaseLayers_SimpleMode_ContainsOnlyEnabledLayers()
        {
            FakeSettingsService settings = CreateSettings(firstEnabled: false, secondEnabled: true);
            BaseLayersPanelViewModel vm = CreateViewModel(settings);

            vm.SimpleMode = true;

            Assert.Single(vm.BaseLayers);
            Assert.Same(settings.BaseLayers[1], vm.BaseLayers[0]);
            Assert.True(vm.BaseLayers[0].Enable);
        }

        [Fact]
        public void SimpleMode_Toggled_RebuildsCollection()
        {
            FakeSettingsService settings = CreateSettings();
            BaseLayersPanelViewModel vm = CreateViewModel(settings);

            Assert.Equal(2, vm.BaseLayers.Count);
            object fullCollection = vm.BaseLayers;

            vm.SimpleMode = true;
            Assert.Single(vm.BaseLayers);
            Assert.NotSame(fullCollection, vm.BaseLayers);

            vm.SimpleMode = false;
            Assert.Equal(2, vm.BaseLayers.Count);
        }

        [Fact]
        public void SelectedItem_DefaultsToNullAndAcceptsAssignment()
        {
            BaseLayersPanelViewModel vm = CreateViewModel(CreateSettings());

            Assert.Null(vm.SelectedItem);
            Assert.Empty(vm.SelectedItems);

            BaseLayerInfo layer = vm.BaseLayers[0];
            vm.SelectedItem = layer;

            Assert.Same(layer, vm.SelectedItem);
            Assert.Single(vm.SelectedItems);
            Assert.Same(layer, vm.SelectedItems[0]);
        }

        [Fact]
        public void ApplyAdvancedStyles_ServiceThrows_WritesErrorMessage()
        {
            FakeBaseLayerService service = new FakeBaseLayerService
            {
                ApplyException = new InvalidOperationException("拉伸参数错误"),
            };
            BaseLayersPanelViewModel vm = CreateViewModel(CreateSettings(), service);

            vm.ApplyAdvancedStyles(vm.BaseLayers[0]);

            Assert.Equal("拉伸参数错误", vm.ErrorMessage);
            Assert.True(vm.HasError);
        }

        [Fact]
        public void ApplyAdvancedStyles_Success_ClearsErrorMessage()
        {
            FakeBaseLayerService service = new FakeBaseLayerService
            {
                ApplyException = new InvalidOperationException("先制造一次错误"),
            };
            BaseLayersPanelViewModel vm = CreateViewModel(CreateSettings(), service);
            BaseLayerInfo layer = vm.BaseLayers[0];

            vm.ApplyAdvancedStyles(layer);
            Assert.True(vm.HasError);

            service.ApplyException = null;
            vm.ApplyAdvancedStyles(layer);

            Assert.Null(vm.ErrorMessage);
            Assert.False(vm.HasError);
            Assert.Single(service.AppliedLayers);
            Assert.Same(layer, service.AppliedLayers[0]);
        }

        [Fact]
        public void SetVisibleAndSetOpacity_ForwardCurrentModelValues()
        {
            FakeBaseLayerService service = new FakeBaseLayerService();
            BaseLayersPanelViewModel vm = CreateViewModel(CreateSettings(), service);
            BaseLayerInfo layer = vm.BaseLayers[0];
            layer.Visible = false;
            layer.Opacity = 0.4;

            vm.SetVisible(layer);
            vm.SetOpacity(layer);

            Assert.Single(service.VisibilityCalls);
            Assert.False(service.VisibilityCalls[0].Visible);
            Assert.Same(layer, service.VisibilityCalls[0].Layer);

            Assert.Single(service.OpacityCalls);
            Assert.Equal(0.4, service.OpacityCalls[0].Opacity);
            Assert.Same(layer, service.OpacityCalls[0].Layer);
        }
    }

    /// <summary>
    /// 底图操作服务的假实现：记录调用，可指定应用样式时抛异常。
    /// </summary>
    public sealed class FakeBaseLayerService : IBaseLayerService
    {
        public Exception ApplyException { get; set; }

        public List<(BaseLayerInfo Layer, bool Visible)> VisibilityCalls { get; } = new List<(BaseLayerInfo, bool)>();

        public List<(BaseLayerInfo Layer, double Opacity)> OpacityCalls { get; } = new List<(BaseLayerInfo, double)>();

        public List<BaseLayerInfo> AppliedLayers { get; } = new List<BaseLayerInfo>();

        public int RefreshWatermarkCount { get; private set; }

        public void SetVisible(BaseLayerInfo layer, bool visible)
        {
            VisibilityCalls.Add((layer, visible));
        }

        public void SetOpacity(BaseLayerInfo layer, double opacity)
        {
            OpacityCalls.Add((layer, opacity));
        }

        public void ApplyAdvancedStyles(BaseLayerInfo layer)
        {
            if (ApplyException != null)
            {
                throw ApplyException;
            }
            AppliedLayers.Add(layer);
        }

        public void RefreshWatermark()
        {
            RefreshWatermarkCount++;
        }
    }
}
