using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.Util;
using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="LayerViewModel"/> 与 <see cref="LayerGroupList"/> 的契约测试：
    /// 空状态、分组刷新（默认组在前、组序、三态可见性、重建退订）、分组开关写设置、
    /// 删除图层与面板关闭。
    /// </summary>
    public class MobileLayerViewModelTests
    {
        private static LayerViewModel CreateViewModel(
            out FakeMobileSettings settings,
            NoopDialogService dialogs = null,
            FakeMobileShell shell = null)
        {
            settings = new FakeMobileSettings();
            return new LayerViewModel(settings, dialogs ?? new NoopDialogService(), shell ?? new FakeMobileShell());
        }

        private static MobileFakeLayer CreateLayer(string name, string group = null, bool visible = true)
        {
            return new MobileFakeLayer
            {
                Name = name,
                Group = group,
                LayerVisible = visible,
            };
        }

        [Fact]
        public void Constructor_NullDialogOrShell_Throws()
        {
            FakeMobileSettings settings = new FakeMobileSettings();

            Assert.Throws<ArgumentNullException>(() => new LayerViewModel(settings, null, new FakeMobileShell()));
            Assert.Throws<ArgumentNullException>(() => new LayerViewModel(settings, new NoopDialogService(), null));
        }

        [Fact]
        public void InitialState_IsEmptyAndHasNoGroups()
        {
            LayerViewModel viewModel = CreateViewModel(out _);

            Assert.True(viewModel.IsEmpty);
            Assert.Null(viewModel.Layers);
            Assert.Empty(viewModel.Groups);
        }

        [Fact]
        public void Update_WithNullLayers_StaysEmptyAndDoesNotThrow()
        {
            LayerViewModel viewModel = CreateViewModel(out _);

            viewModel.Update();

            Assert.True(viewModel.IsEmpty);
            Assert.Empty(viewModel.Groups);
        }

        [Fact]
        public void Update_EmptyLayerCollection_IsEmptyTrue()
        {
            LayerViewModel viewModel = CreateViewModel(out _);
            viewModel.Layers = new TestLayerCollection();

            Assert.True(viewModel.IsEmpty);
            Assert.Empty(viewModel.Groups);
        }

        [Fact]
        public void Update_GroupsUngroupedFirstThenNamedGroupsInFirstSeenOrder()
        {
            LayerViewModel viewModel = CreateViewModel(out _);
            TestLayerCollection layers = new TestLayerCollection();
            MobileFakeLayer first = CreateLayer("甲");
            MobileFakeLayer second = CreateLayer("乙", "G1");
            MobileFakeLayer third = CreateLayer("丙", "G2");
            MobileFakeLayer fourth = CreateLayer("丁", "G1");
            layers.Add(first);
            layers.Add(second);
            layers.Add(third);
            layers.Add(fourth);

            viewModel.Layers = layers;

            Assert.False(viewModel.IsEmpty);
            Assert.Equal(3, viewModel.Groups.Count);

            Assert.Equal(LayerGrouping.DefaultGroupName, viewModel.Groups[0].Name);
            Assert.True(viewModel.Groups[0].IsDefault);
            Assert.Equal(new[] { "甲" }, viewModel.Groups[0].Select(p => p.Name).ToArray());

            Assert.Equal("G1", viewModel.Groups[1].Name);
            Assert.False(viewModel.Groups[1].IsDefault);
            Assert.Equal(new[] { "乙", "丁" }, viewModel.Groups[1].Select(p => p.Name).ToArray());

            Assert.Equal("G2", viewModel.Groups[2].Name);
            Assert.Equal(new[] { "丙" }, viewModel.Groups[2].Select(p => p.Name).ToArray());
        }

        [Fact]
        public void GroupLayers_WritesSettingsAndRaisesNotification()
        {
            LayerViewModel viewModel = CreateViewModel(out FakeMobileSettings settings);
            List<string> changed = new List<string>();
            viewModel.PropertyChanged += (sender, e) => changed.Add(e.PropertyName);

            viewModel.GroupLayers = true;

            Assert.True(settings.GroupLayers);
            Assert.True(viewModel.GroupLayers);
            Assert.Contains(nameof(LayerViewModel.GroupLayers), changed);
        }

        [Fact]
        public void GroupLayers_WithoutSettings_IsFalseAndWritesNothing()
        {
            LayerViewModel viewModel = new LayerViewModel(null, new NoopDialogService(), new FakeMobileShell());

            viewModel.GroupLayers = true;

            Assert.False(viewModel.GroupLayers);
        }

        [Fact]
        public void LayerGroupList_VisibleTextReflectsThreeStateVisibility()
        {
            LayerViewModel viewModel = CreateViewModel(out _);
            TestLayerCollection layers = new TestLayerCollection();
            MobileFakeLayer first = CreateLayer("甲", "G1", true);
            MobileFakeLayer second = CreateLayer("乙", "G1", true);
            layers.Add(first);
            layers.Add(second);
            viewModel.Layers = layers;
            LayerGroupList group = Assert.Single(viewModel.Groups);

            Assert.Equal("全部可见", group.VisibleText);

            second.LayerVisible = false;
            Assert.Null(group.Visible);
            Assert.Equal("部分可见", group.VisibleText);

            first.LayerVisible = false;
            Assert.False(group.Visible);
            Assert.Equal("全部隐藏", group.VisibleText);
        }

        [Fact]
        public void LayerGroupList_SetAllVisible_SetsEveryLayerAndRefreshesText()
        {
            LayerViewModel viewModel = CreateViewModel(out _);
            TestLayerCollection layers = new TestLayerCollection();
            MobileFakeLayer first = CreateLayer("甲", "G1", false);
            MobileFakeLayer second = CreateLayer("乙", "G1", false);
            layers.Add(first);
            layers.Add(second);
            viewModel.Layers = layers;
            LayerGroupList group = Assert.Single(viewModel.Groups);
            Assert.Equal("全部隐藏", group.VisibleText);

            group.SetAllVisible(true);

            Assert.True(first.LayerVisible);
            Assert.True(second.LayerVisible);
            Assert.Equal("全部可见", group.VisibleText);
        }

        [Fact]
        public void Update_DetachesOldGroupsBeforeRebuilding()
        {
            LayerViewModel viewModel = CreateViewModel(out _);
            TestLayerCollection layers = new TestLayerCollection();
            MobileFakeLayer layer = CreateLayer("甲", "G1", true);
            layers.Add(layer);
            viewModel.Layers = layers;
            LayerGroupList oldGroup = Assert.Single(viewModel.Groups);

            // 换一个集合触发重建：旧组必须已退订，否则旧引用会被图层的属性事件继续更新
            viewModel.Layers = new TestLayerCollection();
            layer.LayerVisible = false;

            Assert.Equal("全部可见", oldGroup.VisibleText);
        }

        [Fact]
        public async Task RemoveLayerAsync_NullLayerOrNullLayers_DoesNothing()
        {
            NoopDialogService dialogs = new NoopDialogService { YesNoResult = true };
            LayerViewModel viewModel = CreateViewModel(out _, dialogs);

            await viewModel.RemoveLayerAsync(null);

            viewModel.Layers = null;
            await viewModel.RemoveLayerAsync(CreateLayer("甲"));

            Assert.Empty(dialogs.Errors);
        }

        [Fact]
        public async Task RemoveLayerAsync_Declined_KeepsLayerAndShowsNoError()
        {
            NoopDialogService dialogs = new NoopDialogService { YesNoResult = false };
            LayerViewModel viewModel = CreateViewModel(out _, dialogs);
            TestLayerCollection layers = new TestLayerCollection();
            layers.Add(CreateLayer("甲"));
            viewModel.Layers = layers;

            await viewModel.RemoveLayerAsync((IMapLayerInfo)layers[0]);

            Assert.Single(layers);
            Assert.Empty(dialogs.Errors);
        }

        [Fact]
        public async Task RemoveLayerAsync_ConfirmedButCollectionHasNoEsriLayers_ShowsErrorAndKeepsLayer()
        {
            NoopDialogService dialogs = new NoopDialogService { YesNoResult = true };
            LayerViewModel viewModel = CreateViewModel(out _, dialogs);
            TestLayerCollection layers = new TestLayerCollection();
            layers.Add(CreateLayer("甲"));
            viewModel.Layers = layers;

            await viewModel.RemoveLayerAsync((IMapLayerInfo)layers[0]);

            Assert.Single(layers);
            Assert.Contains("移除图层失败", dialogs.Errors);
        }

        [Fact]
        public void CloseAllPanels_ClosesEverythingInShell()
        {
            FakeMobileShell shell = new FakeMobileShell();
            LayerViewModel viewModel = CreateViewModel(out _, shell: shell);
            shell.OpenPanel(MobilePanel.Layers);
            shell.OpenPanel(MobilePanel.BaseLayers);

            viewModel.CloseAllPanels();

            Assert.False(shell.IsAnyTransientPanelOpen());
        }
    }
}
