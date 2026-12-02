using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.ComponentModel;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B9 工作包 E：图层列表 ViewModel 的契约（D63 合成列表与占位项、L2 退订、分组联动）。
    /// </summary>
    /// <remarks>
    /// 这里刻意不用真实的 <see cref="MapLayerCollection"/>：造“既有成功图层、又有加载失败占位”的状态
    /// 必须走真实加载链路并建移动地理数据库，单测里既慢又脏。面板只依赖 <see cref="ILayerListSource"/>，
    /// 用一个纯内存的假实现就能覆盖同样的语义。
    /// </remarks>
    public class B9LayerListTests
    {
        [Fact]
        public void Items_InitialValue_ContainsRealLayersAndUnloadedEntriesInSavedOrder()
        {
            var source = new FakeLayerListSource();
            MapLayerInfo first = CreateLayer("图层A");
            MapLayerInfo second = CreateLayer("图层C");
            source.AddLayer(first);
            source.AddLayer(second);
            UnloadedLayerEntry failedAtZero = CreateUnloaded(0, "坏图层0");
            UnloadedLayerEntry failedAtTwo = CreateUnloaded(2, "坏图层2");
            source.AddUnloaded(failedAtZero);
            source.AddUnloaded(failedAtTwo);

            using var vm = CreateViewModel(source);

            // 占位项按原索引插回：0 在最前，2 落在 A 与 C 之间
            Assert.Equal(new object[] { failedAtZero, first, failedAtTwo, second }, vm.Items);
        }

        [Fact]
        public void Items_TracksLayerCollectionChanges()
        {
            var source = new FakeLayerListSource();
            using var vm = CreateViewModel(source);
            Assert.Empty(vm.Items);

            MapLayerInfo a = CreateLayer("图层A");
            source.AddLayer(a);
            Assert.Equal(new object[] { a }, vm.Items);

            MapLayerInfo b = CreateLayer("图层B");
            source.AddLayer(b);
            Assert.Equal(new object[] { a, b }, vm.Items);

            source.RemoveLayer(a);
            Assert.Equal(new object[] { b }, vm.Items);
        }

        [Fact]
        public void Items_TracksUnloadedLayersChangedExternally()
        {
            var source = new FakeLayerListSource();
            MapLayerInfo a = CreateLayer("图层A");
            source.AddLayer(a);
            using var vm = CreateViewModel(source);

            UnloadedLayerEntry entry = CreateUnloaded(0, "坏图层");
            source.AddUnloaded(entry);
            Assert.Equal(new object[] { entry, a }, vm.Items);

            source.RemoveUnloaded(entry);
            Assert.Equal(new object[] { a }, vm.Items);
        }

        [Fact]
        public void SelectedItem_RejectsUnloadedLayerEntryAndKeepsOriginal()
        {
            var source = new FakeLayerListSource();
            MapLayerInfo a = CreateLayer("图层A");
            source.AddLayer(a);
            source.Selected = a;
            using var vm = CreateViewModel(source);
            UnloadedLayerEntry entry = CreateUnloaded(1, "坏图层");
            source.AddUnloaded(entry);

            vm.SelectedItem = entry;

            Assert.Same(a, vm.SelectedItem);
            Assert.Same(a, source.Selected);
        }

        [Fact]
        public void SelectedItem_SyncsBothWaysWithLayerCollection()
        {
            var source = new FakeLayerListSource();
            MapLayerInfo a = CreateLayer("图层A");
            MapLayerInfo b = CreateLayer("图层B");
            source.AddLayer(a);
            source.AddLayer(b);
            using var vm = CreateViewModel(source);
            Assert.Null(vm.SelectedItem);

            source.Selected = b;
            Assert.Same(b, vm.SelectedItem);

            vm.SelectedItem = a;
            Assert.Same(a, source.Selected);

            vm.SelectedItem = null;
            Assert.Null(source.Selected);
            Assert.Null(vm.SelectedItem);
        }

        [Fact]
        public void RemoveUnloaded_RemovesFromItemsAndUnloadedLayers()
        {
            var source = new FakeLayerListSource();
            MapLayerInfo a = CreateLayer("图层A");
            source.AddLayer(a);
            UnloadedLayerEntry entry = CreateUnloaded(1, "坏图层");
            source.AddUnloaded(entry);
            using var vm = CreateViewModel(source);
            Assert.Contains(entry, vm.Items);

            vm.RemoveUnloaded(entry);

            Assert.DoesNotContain(entry, vm.Items);
            Assert.Empty(source.UnloadedLayers);
        }

        [Fact]
        public void ViewType_ReadsAndPersistsSettings()
        {
            var settings = new FakeSettingsService { LastLayerListGroupType = 2 };
            using var vm = new LayerListPanelViewModel(new FakeLayerListSource(), settings, new FakeLogger());
            Assert.Equal(2, vm.ViewType);

            vm.ViewType = 1;

            Assert.Equal(1, settings.LastLayerListGroupType);
        }

        [Fact]
        public void UseCompactLayerList_ReadsSettingsAndFollowsChanges()
        {
            var settings = new FakeSettingsService { UseCompactLayerList = true };
            using var vm = new LayerListPanelViewModel(new FakeLayerListSource(), settings, new FakeLogger());
            Assert.True(vm.UseCompactLayerList);

            settings.UseCompactLayerList = false;
            settings.RaisePropertyChanged(nameof(ISettingsService.UseCompactLayerList));

            Assert.False(vm.UseCompactLayerList);
        }

        [Fact]
        public void Groups_GroupLayersAndSetGroupVisibleSyncsWholeGroup()
        {
            var source = new FakeLayerListSource();
            MapLayerInfo first = CreateLayer("图层A", "组1");
            MapLayerInfo second = CreateLayer("图层B", "组1");
            MapLayerInfo third = CreateLayer("图层C", "组2");
            MapLayerInfo ungrouped = CreateLayer("图层D");
            source.AddLayer(first);
            source.AddLayer(second);
            source.AddLayer(third);
            source.AddLayer(ungrouped);
            using var vm = CreateViewModel(source);
            Assert.Equal(["（无）", "组1", "组2"], vm.Groups.Select(p => p.Name));
            Assert.True(vm.Groups[0].IsNull);
            Assert.True(vm.Groups[0].Visible);

            GroupInfo group1 = vm.Groups.Single(p => p.Name == "组1");
            group1.Visible = false;
            vm.SetGroupVisible(group1);

            Assert.False(first.LayerVisible);
            Assert.False(second.LayerVisible);
            Assert.True(third.LayerVisible);
            Assert.True(ungrouped.LayerVisible);
            // 分组可见性是三态的：整组都不可见后变成 false
            Assert.False(group1.Visible);
        }

        [Fact]
        public void Dispose_UnsubscribesSettingsPropertyChanged()
        {
            var settings = new FakeSettingsService();
            using var vm = new LayerListPanelViewModel(new FakeLayerListSource(), settings, new FakeLogger());
            var changed = new List<string>();
            vm.PropertyChanged += (_, e) => changed.Add(e.PropertyName);

            settings.RaisePropertyChanged(nameof(ISettingsService.UseCompactLayerList));
            Assert.Contains(nameof(LayerListPanelViewModel.UseCompactLayerList), changed);

            changed.Clear();
            vm.Dispose();
            settings.RaisePropertyChanged(nameof(ISettingsService.UseCompactLayerList));

            Assert.DoesNotContain(nameof(LayerListPanelViewModel.UseCompactLayerList), changed);
        }

        [Fact]
        public void MapLayerCollectionSource_WorksWithEmptyCollection()
        {
            // 生产用的适配器不依赖移动地理数据库，空集合也能构造
            using var source = new MapLayerCollectionSource(new MapLayerCollection());
            using var vm = new LayerListPanelViewModel(source, new FakeSettingsService(), new FakeLogger());

            Assert.Empty(vm.Items);
            Assert.Empty(vm.Groups);
            Assert.Null(vm.SelectedItem);
        }

        private static LayerListPanelViewModel CreateViewModel(FakeLayerListSource source)
        {
            return new LayerListPanelViewModel(source, new FakeSettingsService(), new FakeLogger());
        }

        private static MapLayerInfo CreateLayer(string name, string group = null, bool visible = true)
        {
            // 纯 DTO 的 MapLayerInfo 实现，不碰移动地理数据库
            MapLayerInfo layer = EmptyMapLayerInfo.CreateTemplate();
            layer.Name = name;
            layer.Group = group;
            layer.LayerVisible = visible;
            return layer;
        }

        private static UnloadedLayerEntry CreateUnloaded(int index, string name)
        {
            return new UnloadedLayerEntry(index, new LayerInfo { Name = name }, "数据源不存在");
        }
    }

    /// <summary>
    /// <see cref="ILayerListSource"/> 的纯内存假实现。
    /// </summary>
    internal sealed class FakeLayerListSource : ILayerListSource
    {
        private readonly ObservableCollection<ILayerInfo> layers = new ObservableCollection<ILayerInfo>();
        private readonly ObservableCollection<UnloadedLayerEntry> unloadedLayers = new ObservableCollection<UnloadedLayerEntry>();
        private IMapLayerInfo selected;

        public FakeLayerListSource()
        {
            UnloadedLayers = new ReadOnlyObservableCollection<UnloadedLayerEntry>(unloadedLayers);
        }

        public IReadOnlyList<ILayerInfo> Layers => layers;

        public ReadOnlyObservableCollection<UnloadedLayerEntry> UnloadedLayers { get; }

        public IMapLayerInfo Selected
        {
            get => selected;
            set
            {
                if (ReferenceEquals(selected, value))
                {
                    return;
                }
                selected = value;
                PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Selected)));
            }
        }

        public event NotifyCollectionChangedEventHandler LayersChanged;
        public event EventHandler<LayerCollection.LayerPropertyChangedEventArgs> LayerPropertyChanged;
        public event PropertyChangedEventHandler PropertyChanged;

        public void AddLayer(IMapLayerInfo layer)
        {
            layers.Add(layer);
            layer.PropertyChanged += Layer_PropertyChanged;
            LayersChanged?.Invoke(this, new NotifyCollectionChangedEventArgs(NotifyCollectionChangedAction.Add, layer));
        }

        public void RemoveLayer(IMapLayerInfo layer)
        {
            layers.Remove(layer);
            layer.PropertyChanged -= Layer_PropertyChanged;
            LayersChanged?.Invoke(this, new NotifyCollectionChangedEventArgs(NotifyCollectionChangedAction.Remove, layer));
        }

        public void AddUnloaded(UnloadedLayerEntry entry)
        {
            unloadedLayers.Add(entry);
        }

        public void RemoveUnloaded(UnloadedLayerEntry entry)
        {
            unloadedLayers.Remove(entry);
        }

        public void Dispose()
        {
            foreach (ILayerInfo layer in layers)
            {
                layer.PropertyChanged -= Layer_PropertyChanged;
            }
        }

        private void Layer_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            LayerPropertyChanged?.Invoke(
                this,
                new LayerCollection.LayerPropertyChangedEventArgs(sender as ILayerInfo, e.PropertyName));
        }
    }
}
