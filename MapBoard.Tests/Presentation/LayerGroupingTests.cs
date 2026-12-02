using MapBoard.Presentation.Util;
using System;
using System.Collections.Generic;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B10.1：图层面板的分组规则。安卓端原来在 ViewModel 里手写这段逻辑、还包着空 catch，
    /// 挪到共享层后由这里守住“默认组在前、组名去重、三态可见性”。
    /// </summary>
    public class LayerGroupingTests
    {
        private sealed class FakeLayer
        {
            public FakeLayer(string group, bool visible)
            {
                Group = group;
                Visible = visible;
            }

            public string Group { get; }

            public bool Visible { get; }
        }

        private static IReadOnlyList<LayerGroup<FakeLayer>> Build(params FakeLayer[] layers)
            => LayerGrouping.Build(layers, p => p.Group, p => p.Visible);

        [Fact]
        public void Build_EmptyInput_ReturnsNoGroups()
        {
            Assert.Empty(Build());
        }

        [Fact]
        public void Build_AllUngrouped_ReturnsSingleDefaultGroup()
        {
            var groups = Build(new FakeLayer(null, true), new FakeLayer(string.Empty, true));

            var group = Assert.Single(groups);
            Assert.Equal(LayerGrouping.DefaultGroupName, group.Name);
            Assert.True(group.IsDefault);
            Assert.Equal(2, group.Layers.Count);
        }

        [Fact]
        public void Build_DefaultGroupComesFirst()
        {
            var groups = Build(
                new FakeLayer("甲组", true),
                new FakeLayer(null, true),
                new FakeLayer("乙组", true));

            Assert.Equal(3, groups.Count);
            Assert.Equal(LayerGrouping.DefaultGroupName, groups[0].Name);
            Assert.True(groups[0].IsDefault);
            Assert.False(groups[1].IsDefault);
            Assert.Equal("甲组", groups[1].Name);
            Assert.Equal("乙组", groups[2].Name);
        }

        [Fact]
        public void Build_GroupsWithoutUngrouped_KeepFirstAppearanceOrder()
        {
            var groups = Build(
                new FakeLayer("乙", true),
                new FakeLayer("甲", true),
                new FakeLayer("乙", true));

            Assert.Equal(2, groups.Count);
            Assert.Equal("乙", groups[0].Name);
            Assert.Equal(2, groups[0].Layers.Count);
            Assert.Equal("甲", groups[1].Name);
        }

        [Fact]
        public void Build_NoUngrouped_DoesNotAddDefaultGroup()
        {
            var groups = Build(new FakeLayer("甲", true));

            var group = Assert.Single(groups);
            Assert.False(group.IsDefault);
        }

        [Fact]
        public void Build_AllVisible_SetsVisibleTrue()
        {
            var groups = Build(new FakeLayer("甲", true), new FakeLayer("甲", true));

            Assert.True(groups[0].Visible);
        }

        [Fact]
        public void Build_NoneVisible_SetsVisibleFalse()
        {
            var groups = Build(new FakeLayer("甲", false), new FakeLayer("甲", false));

            Assert.False(groups[0].Visible);
        }

        [Fact]
        public void Build_PartiallyVisible_SetsVisibleNull()
        {
            var groups = Build(new FakeLayer("甲", true), new FakeLayer("甲", false));

            Assert.Null(groups[0].Visible);
        }

        [Fact]
        public void Build_NullLayers_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => LayerGrouping.Build<FakeLayer>(null, p => p.Group, p => p.Visible));
        }

        [Fact]
        public void Build_NullGroupSelector_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => LayerGrouping.Build(new[] { new FakeLayer("甲", true) }, null, p => p.Visible));
        }

        [Fact]
        public void GetVisible_EmptyCollection_ReturnsFalse()
        {
            Assert.False(LayerGrouping.GetVisible(Array.Empty<FakeLayer>(), p => p.Visible));
        }
    }
}
