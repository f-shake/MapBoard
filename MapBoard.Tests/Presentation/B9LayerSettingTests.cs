using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.Presentation.ViewModels.Panels;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B9 工作包 F：图层设置面板迁 VM 之后的状态与配置读写契约。
    /// </summary>
    /// <remarks>
    /// 用 <see cref="FakeMapLayer"/> 代替真实图层：真实图层需要移动地理数据库，而本批要验证的是
    /// 「界面状态 ↔ 模型属性」的搬运关系，不是 Esri 图层本身。样式应用（<c>ApplyStyle</c>）在假图层上
    /// 必然失败，正好用例里能断言“失败提示 + 日志”这一条异常行为。
    /// </remarks>
    public class B9LayerSettingTests
    {
        private const string DefaultKeyName = "（默认）";

        [Fact]
        public void LoadStyles_ReadsLabelsKeysAndKeyFieldsFromSelectedLayer()
        {
            SymbolInfo defaultSymbol = new SymbolInfo { Size = 12 };
            UniqueValueRendererInfo renderer = new UniqueValueRendererInfo
            {
                KeyFieldName = "b|a",
                DefaultSymbol = defaultSymbol,
            };
            renderer.Symbols.Add("1|2", new SymbolInfo { Size = 3 });
            FieldInfo fieldA = new FieldInfo("a", "字段A", FieldInfoType.Text);
            FieldInfo fieldB = new FieldInfo("b", "字段B", FieldInfoType.Integer);
            FieldInfo fieldC = new FieldInfo("c", "字段C", FieldInfoType.DateTime);
            LabelInfo label = new LabelInfo { WhereClause = "x > 1" };

            (LayerSettingPanelViewModel vm, _, _, _, _) =
                Create([fieldA, fieldB, fieldC], renderer, [label]);

            vm.LoadStyles();

            Assert.Single(vm.Labels);
            Assert.Equal("x > 1", vm.Labels[0].WhereClause);
            Assert.Same(vm.Labels[0], vm.Label);

            // 默认 Key 永远排第一，符号取渲染器里定义的默认符号
            Assert.Equal(2, vm.Keys.Count);
            Assert.Equal(DefaultKeyName, vm.Keys[0].Key);
            Assert.Same(defaultSymbol, vm.Keys[0].Symbol);
            Assert.Equal("1|2", vm.Keys[1].Key);
            Assert.Same(vm.Keys[0], vm.SelectedKey);

            // 只有能作为渲染器 Key 的字段（Text/Integer/Float）进列表，并按原 Key 顺序 b、a 排序
            Assert.Equal(new[] { "b", "a" }, vm.KeyFields.Select(p => p.ObjectData.Name));
            Assert.All(vm.KeyFields, p => Assert.True(p.IsSelected));
            Assert.Equal("字段B, 字段A", vm.KeyFieldsComboBoxText);
            Assert.True(vm.IsClassesButtonEnabled);
            Assert.True(vm.IsAddKeyButtonEnabled);
            Assert.False(vm.IsChangeOrDeleteKeyButtonEnabled);
        }

        [Fact]
        public async Task SaveStylesAsync_WritesRendererAndLabelsBackToLayer()
        {
            FieldInfo fieldA = new FieldInfo("a", "字段A", FieldInfoType.Text);
            FieldInfo fieldB = new FieldInfo("b", "字段B", FieldInfoType.Text);
            (LayerSettingPanelViewModel vm, FakeMapLayer layer, _, _, _) =
                Create([fieldA, fieldB], new UniqueValueRendererInfo(), []);
            vm.LoadStyles();

            vm.KeyFields[0].IsSelected = true;
            vm.KeyFields[1].IsSelected = true;

            SymbolInfo defaultSymbol = new SymbolInfo { Size = 21 };
            SymbolInfo customSymbol = new SymbolInfo { Size = 7 };
            vm.Keys[0].Symbol = defaultSymbol;
            vm.Keys.Add(new KeySymbolPair("k1", customSymbol));
            vm.SelectedKey = vm.Keys[1];
            vm.Labels.Add(new LabelInfo { WhereClause = "y" });

            await vm.SaveStylesAsync();

            Assert.Equal("a|b", layer.Renderer.KeyFieldName);
            Assert.Same(defaultSymbol, layer.Renderer.DefaultSymbol);
            Assert.Same(customSymbol, layer.Renderer.Symbols["k1"]);
            Assert.Single(layer.Labels);
            Assert.Equal("y", layer.Labels[0].WhereClause);
        }

        [Fact]
        public async Task CreateLayerViewModel_Edit_RenamesLayer()
        {
            TestLayerCollection layers = new TestLayerCollection();
            FakeMapLayer layer = new FakeMapLayer("A");
            layers.Add(layer);
            CreateLayerViewModel vm = new CreateLayerViewModel(layers, layer, new FakeLogger());

            vm.LayerName = "B";
            Assert.True(await vm.CommitAsync());
            Assert.Equal("B", layer.Name);
        }

        [Fact]
        public async Task CreateLayerViewModel_Edit_DuplicateName_ShowsErrorAndKeepsOldName()
        {
            TestLayerCollection layers = new TestLayerCollection();
            FakeMapLayer first = new FakeMapLayer("A");
            FakeMapLayer second = new FakeMapLayer("B");
            layers.Add(first);
            layers.Add(second);
            CreateLayerViewModel vm = new CreateLayerViewModel(layers, first, new FakeLogger());

            vm.LayerName = "B";
            Assert.False(await vm.CommitAsync());
            Assert.Equal("A", first.Name);
            Assert.Equal("该名称的文件已存在", vm.Message);
        }

        [Fact]
        public async Task SaveStylesAsync_ApplyStyleFailure_ShowsErrorAndLogs()
        {
            FieldInfo fieldA = new FieldInfo("a", "字段A", FieldInfoType.Text);
            (LayerSettingPanelViewModel vm, _, _, NoopDialogService dialog, FakeLogger logger) =
                Create([fieldA], new UniqueValueRendererInfo(), []);
            vm.LoadStyles();

            await vm.SaveStylesAsync();

            Assert.Contains("图层样式加载失败", dialog.Errors);
            Assert.Contains(logger.Errors, p => p.Message == "图层样式加载失败");
        }

        [Fact]
        public void KeyButtonStates_FollowFieldSelectionAndSelectedKey()
        {
            FieldInfo fieldA = new FieldInfo("a", "字段A", FieldInfoType.Text);
            FieldInfo fieldB = new FieldInfo("b", "字段B", FieldInfoType.Text);
            (LayerSettingPanelViewModel vm, _, _, _, _) =
                Create([fieldA, fieldB], new UniqueValueRendererInfo(), []);
            vm.LoadStyles();

            List<string> changed = new List<string>();
            vm.PropertyChanged += (s, e) => changed.Add(e.PropertyName);

            Assert.False(vm.IsAddKeyButtonEnabled);
            vm.KeyFields[0].IsSelected = true;
            Assert.True(vm.IsAddKeyButtonEnabled);
            Assert.Contains(nameof(LayerSettingPanelViewModel.IsAddKeyButtonEnabled), changed);
            Assert.Contains(nameof(LayerSettingPanelViewModel.KeyFieldsComboBoxText), changed);

            changed.Clear();
            Assert.False(vm.IsChangeOrDeleteKeyButtonEnabled);
            vm.SelectedKey = new KeySymbolPair("x", new SymbolInfo());
            Assert.True(vm.IsChangeOrDeleteKeyButtonEnabled);
            Assert.Contains(nameof(LayerSettingPanelViewModel.IsChangeOrDeleteKeyButtonEnabled), changed);

            changed.Clear();
            vm.SelectedKey = vm.Keys[0];
            Assert.False(vm.IsChangeOrDeleteKeyButtonEnabled);
            Assert.Contains(nameof(LayerSettingPanelViewModel.IsChangeOrDeleteKeyButtonEnabled), changed);
        }

        [Fact]
        public async Task GenerateKeysAsync_UnderLimit_CreatesCartesianProduct()
        {
            FieldInfo fieldA = new FieldInfo("a", "字段A", FieldInfoType.Text);
            FieldInfo fieldB = new FieldInfo("b", "字段B", FieldInfoType.Text);
            TestLayerCollection layers = new TestLayerCollection();
            FakeMapLayer layer = new FakeMapLayer("L1") { Fields = [fieldA, fieldB] };
            layers.Add(layer);
            layers.Selected = layer;
            NoopDialogService dialog = new NoopDialogService();
            TestableLayerSettingViewModel vm = new TestableLayerSettingViewModel(
                layers, dialog, new FakeLogger(),
                new Dictionary<string, string[]>
                {
                    ["a"] = ["x", "y"],
                    ["b"] = ["1", "2", "3"],
                });
            vm.LoadStyles();
            vm.KeyFields[0].IsSelected = true;
            vm.KeyFields[1].IsSelected = true;

            await vm.GenerateKeysAsync();

            // 1 个默认项 + 2 × 3 个组合
            Assert.Equal(7, vm.Keys.Count);
            Assert.Contains(vm.Keys, p => p.Key == "x|1");
            Assert.Contains(vm.Keys, p => p.Key == "y|3");
            Assert.Empty(dialog.Errors);
        }

        [Fact]
        public async Task GenerateKeysAsync_OverLimit_ShowsErrorAndGeneratesNothing()
        {
            FieldInfo fieldA = new FieldInfo("a", "字段A", FieldInfoType.Text);
            FieldInfo fieldB = new FieldInfo("b", "字段B", FieldInfoType.Text);
            TestLayerCollection layers = new TestLayerCollection();
            FakeMapLayer layer = new FakeMapLayer("L1") { Fields = [fieldA, fieldB] };
            layers.Add(layer);
            layers.Selected = layer;
            NoopDialogService dialog = new NoopDialogService();
            TestableLayerSettingViewModel vm = new TestableLayerSettingViewModel(
                layers, dialog, new FakeLogger(),
                new Dictionary<string, string[]>
                {
                    ["a"] = [.. Enumerable.Range(0, 11).Select(p => $"a{p}")],
                    ["b"] = [.. Enumerable.Range(0, 10).Select(p => $"b{p}")],
                });
            vm.LoadStyles();
            vm.KeyFields[0].IsSelected = true;
            vm.KeyFields[1].IsSelected = true;

            await vm.GenerateKeysAsync();

            Assert.Single(vm.Keys);
            Assert.Contains("唯一值的组合超过了100项，请手动设置", dialog.Errors);
        }

        [Fact]
        public async Task ConvertLabelAsync_InvalidJson_WritesErrorAndDoesNotThrow()
        {
            FieldInfo fieldA = new FieldInfo("a", "字段A", FieldInfoType.Text);
            (LayerSettingPanelViewModel vm, _, _, NoopDialogService dialog, _) =
                Create([fieldA], new UniqueValueRendererInfo(), []);
            vm.LoadStyles();
            vm.Label = new LabelInfo { UseRawJson = true, RawJson = "{not a valid json" };

            await vm.ConvertLabelAsync();

            Assert.Equal("转换失败", vm.ErrorMessage);
            Assert.Contains("转换失败", dialog.Errors);
        }

        private static (LayerSettingPanelViewModel Vm, FakeMapLayer Layer, TestLayerCollection Layers, NoopDialogService Dialog, FakeLogger Logger)
            Create(IEnumerable<FieldInfo> fields, UniqueValueRendererInfo renderer, IEnumerable<LabelInfo> labels)
        {
            TestLayerCollection layers = new TestLayerCollection();
            FakeMapLayer layer = new FakeMapLayer("L1")
            {
                Fields = fields?.ToArray() ?? [],
                Renderer = renderer ?? new UniqueValueRendererInfo(),
                Labels = labels?.ToArray() ?? [],
            };
            layers.Add(layer);
            layers.Selected = layer;
            NoopDialogService dialog = new NoopDialogService();
            FakeLogger logger = new FakeLogger();
            LayerSettingPanelViewModel vm = CreateViewModel(layers, dialog, logger);
            return (vm, layer, layers, dialog, logger);
        }

        private static LayerSettingPanelViewModel CreateViewModel(
            MapLayerCollection layers, IDialogService dialog, ILoggerAdapter logger)
        {
            return new LayerSettingPanelViewModel(layers, dialog, logger)
            {
                Settings = new FakeSettingsService(),
            };
        }

        /// <summary>
        /// 图层集合的测试替身：把 <c>LayerList</c> 暴露成可添加的入口。
        /// </summary>
        private sealed class TestLayerCollection : MapLayerCollection
        {
            public void Add(ILayerInfo layer)
            {
                LayerList.Add(layer);
            }
        }

        /// <summary>
        /// 可控制唯一值来源的 ViewModel：生产实现要查地理数据库，单测用固定值。
        /// </summary>
        private sealed class TestableLayerSettingViewModel : LayerSettingPanelViewModel
        {
            private readonly IReadOnlyDictionary<string, string[]> uniqueValues;

            public TestableLayerSettingViewModel(
                MapLayerCollection layers,
                IDialogService dialog,
                ILoggerAdapter logger,
                IReadOnlyDictionary<string, string[]> uniqueValues)
                : base(layers, dialog, logger)
            {
                this.uniqueValues = uniqueValues;
            }

            protected override Task<IReadOnlyList<string>> GetUniqueFieldValuesAsync(FieldInfo field)
            {
                string[] values = uniqueValues.TryGetValue(field.Name, out string[] found) ? found : Array.Empty<string>();
                return Task.FromResult<IReadOnlyList<string>>(values);
            }
        }

        /// <summary>
        /// 纯内存图层：只实现设置面板用到的属性，样式应用会因没有 Esri 图层而失败（用例专门断言这一点）。
        /// </summary>
        private sealed class FakeMapLayer : LayerInfo, IMapLayerInfo
        {
            public FakeMapLayer(string name)
            {
                Name = name;
                Fields = [];
                Labels = [];
            }

            public event EventHandler<FeaturesChangedEventArgs> FeaturesChanged;

            public event EventHandler Unattached;

            public bool CanEdit => true;

            public global::Esri.ArcGISRuntime.Geometry.GeometryType GeometryType => global::Esri.ArcGISRuntime.Geometry.GeometryType.Point;

            public ObservableCollection<FeaturesChangedEventArgs> Histories { get; } = new ObservableCollection<FeaturesChangedEventArgs>();

            public bool IsLoaded => true;

            public FeatureLayer Layer => null;

            public long NumberOfFeatures => 0;

            public Task AddFeatureAsync(Feature feature, FeaturesChangedSource source) => Task.CompletedTask;

            public Task AddFeatureAsync(Feature feature, FeaturesChangedSource source, bool rebuildFeatures) => Task.CompletedTask;

            public Task<IEnumerable<Feature>> AddFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source)
                => Task.FromResult<IEnumerable<Feature>>(Array.Empty<Feature>());

            public Task<IEnumerable<Feature>> AddFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source, bool rebuildFeatures)
                => Task.FromResult<IEnumerable<Feature>>(Array.Empty<Feature>());

            public Feature CreateFeature() => null;

            public Feature CreateFeature(IEnumerable<KeyValuePair<string, object>> attributes, Geometry geometry) => null;

            public Task DeleteFeatureAsync(Feature feature, FeaturesChangedSource source) => Task.CompletedTask;

            public Task DeleteFeaturesAsync(IEnumerable<Feature> features, FeaturesChangedSource source) => Task.CompletedTask;

            public SymbolInfo GetDefaultSymbol() => SymbolInfo.DefaultPointSymbol;

            public global::Esri.ArcGISRuntime.Mapping.Layer GetLayerForLayerList() => null;

            public Task LoadAsync() => Task.CompletedTask;

            public Task<Envelope> QueryExtentAsync(QueryParameters parameters) => Task.FromResult<Envelope>(null);

            public Task<FeatureQueryResult> QueryFeaturesAsync(QueryParameters parameters) => Task.FromResult<FeatureQueryResult>(null);

            public Task ReloadAsync(MapLayerCollection layers) => Task.CompletedTask;

            public Task UpdateFeatureAsync(UpdatedFeature feature, FeaturesChangedSource source) => Task.CompletedTask;

            public Task UpdateFeaturesAsync(IEnumerable<UpdatedFeature> features, FeaturesChangedSource source) => Task.CompletedTask;

            public Task DeleteAsync() => Task.CompletedTask;

            public void Dispose()
            {
            }
        }
    }
}
