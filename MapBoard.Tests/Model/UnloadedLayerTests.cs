using Esri.ArcGISRuntime.Geometry;
using MapBoard.IO;
using MapBoard.Tests.TestInfrastructure;
using MapBoard.Mapping.Model;
using System;
using System.Collections.Generic;
using System.Collections.Specialized;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Xunit;
using ELayerCollection = Esri.ArcGISRuntime.Mapping.LayerCollection;
using MLayerCollection = MapBoard.Model.LayerCollection;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// D17/D63：加载失败的图层必须保留配置、按原索引写回，并给界面一条可删除、可观察的占位记录。
    /// <para>
    /// 这里跑的是真实的加载链路（会在临时目录里建一个移动地理数据库），所以整个测试类共用同一个数据目录：
    /// <see cref="MobileGeodatabase.MgdbFilePath"/> 由 <see cref="MobileGeodatabase.InitializeAsync"/>
    /// 注入的数据目录算出，而库连接是进程级静态单例——若每个用例各建一个目录，用例顺序就会影响结果。
    /// 目录固定放在 %TEMP% 下、类初始化时重建，不碰真实用户数据目录，也不会一次跑测试就留下一个新目录。
    /// </para>
    /// <para>
    /// **历史约束（B9 A7；B11.1 起改为注入的实例）**：本类会把进程级的工程数据库路径
    /// 指到 %TEMP% 并保持到进程结束，因此“进程内碰 MGDB 的测试”目前只能是它一个；若将来有第二处，
    /// 静态构造里的守卫会先红，而不是把测试数据写进真实数据目录。
    /// </para>
    /// </summary>
    public class UnloadedLayerTests
    {
        /// <summary>
        /// 共用的临时工程目录。
        /// </summary>
        private static readonly string DataDirectory =
            Path.Combine(Path.GetTempPath(), "MapBoardTests", "unloaded-layers");

        /// <summary>
        /// 配置里引用一个不存在的要素类，用来制造“数据源不存在”的加载失败。
        /// </summary>
        private const string MissingSourceName = "NotExistingTable";

        /// <summary>
        /// 本类共用的目录集合（临时目录，不碰真实数据目录）。
        /// </summary>
        private static readonly IFolderPaths Paths;

        static UnloadedLayerTests()
        {
            try
            {
                Directory.Delete(DataDirectory, true);
            }
            catch
            {
                // 上次运行残留的目录删不掉也无所谓：数据源名是随机的，不会读到旧表
            }
            Directory.CreateDirectory(DataDirectory);
            // B11.1 起目录集合是注入的实例；本类共用一个临时数据目录，路径在首次构造时确定
            Paths = new TestFolderPaths(Path.Combine(Path.GetTempPath(), "MapBoardTests", "unloaded-layers-paths")) { DataPath = DataDirectory };
            // 如果本进程里已经有别的代码先初始化过 MobileGeodatabase，库路径会钉在别处；
            // 这时宁可让用例失败，也不能把测试数据写进真实的数据目录
            if (MobileGeodatabase.MgdbFilePath != null
                && !MobileGeodatabase.MgdbFilePath.StartsWith(DataDirectory + Path.DirectorySeparatorChar, StringComparison.OrdinalIgnoreCase))
            {
                throw new InvalidOperationException(
                    $"工程数据库路径已被初始化为 {MobileGeodatabase.MgdbFilePath}，无法在本用例的临时目录中运行");
            }
        }

        [Fact]
        public async Task LoadAsync_WithMissingDataSource_RecordsSingleUnloadedLayer()
        {
            MapLayerCollection layers = await LoadLayersAsync($$"""
                {"Layers":[{"Name":"数据源缺失的图层","SourceName":"{{MissingSourceName}}"}]}
                """);

            UnloadedLayerEntry entry = Assert.Single(layers.UnloadedLayers);
            Assert.Equal(0, entry.Index);
            Assert.Equal("数据源缺失的图层", entry.Name);
            Assert.Equal(MissingSourceName, entry.Layer.SourceName);
            Assert.False(string.IsNullOrWhiteSpace(entry.ErrorMessage), "失败条目必须带上可读的错误摘要");
            Assert.Single(layers.LoadErrors);
            Assert.Equal("数据源缺失的图层", layers.LoadErrors[0].Name);
            // 加载失败的图层不会进入图层列表
            Assert.Empty(layers);
        }

        [Fact]
        public async Task LoadAsync_WithMiddleFailure_LoadsLaterLayersAndSavesFailureAtOriginalIndex()
        {
            string firstTable = await CreateTableAsync();
            string thirdTable = await CreateTableAsync();
            MapLayerCollection layers = await LoadLayersAsync($$"""
                {"Layers":[
                    {"Name":"好图层A","SourceName":"{{firstTable}}"},
                    {"Name":"坏图层B","SourceName":"{{MissingSourceName}}"},
                    {"Name":"好图层C","SourceName":"{{thirdTable}}"}
                ]}
                """);

            // 失败之后的那条照常加载
            Assert.Equal(["好图层A", "好图层C"], layers.Select(p => p.Name));
            UnloadedLayerEntry entry = Assert.Single(layers.UnloadedLayers);
            Assert.Equal(1, entry.Index);

            // 保存时按原索引插回：顺序与压盖次序都不能变
            string savedPath = Path.Combine(DataDirectory, "saved-middle-failure.json");
            layers.Save(savedPath);
            MLayerCollection saved = MLayerCollection.FromFile(savedPath);
            Assert.Equal(["好图层A", "坏图层B", "好图层C"], saved.Select(p => p.Name));
            Assert.Equal(MissingSourceName, saved[1].SourceName);
        }

        [Fact]
        public async Task RemoveUnloaded_DropsEntryAndExcludesItFromSave()
        {
            string goodTable = await CreateTableAsync();
            MapLayerCollection layers = await LoadLayersAsync($$"""
                {"Layers":[
                    {"Name":"好图层","SourceName":"{{goodTable}}"},
                    {"Name":"坏图层","SourceName":"{{MissingSourceName}}"}
                ]}
                """);

            UnloadedLayerEntry entry = Assert.Single(layers.UnloadedLayers);
            layers.RemoveUnloaded(entry);

            Assert.Empty(layers.UnloadedLayers);
            string savedPath = Path.Combine(DataDirectory, "saved-after-remove.json");
            layers.Save(savedPath);
            MLayerCollection saved = MLayerCollection.FromFile(savedPath);
            // 删掉占位之后，保存结果里不该再有那条坏图层
            Assert.Equal(["好图层"], saved.Select(p => p.Name));
        }

        [Fact]
        public async Task RestoreUnloaded_PutsEntryBackAtOriginalIndex()
        {
            // 界面在“删除占位但落盘失败”时会把它插回去（D63 的回滚路径）。
            // 这里只验“插回去之后仍按原索引写回”，不需要制造真实 IO 失败。
            string firstTable = await CreateTableAsync();
            string thirdTable = await CreateTableAsync();
            MapLayerCollection layers = await LoadLayersAsync($$"""
                {"Layers":[
                    {"Name":"好图层A","SourceName":"{{firstTable}}"},
                    {"Name":"坏图层B","SourceName":"{{MissingSourceName}}"},
                    {"Name":"好图层C","SourceName":"{{thirdTable}}"}
                ]}
                """);

            UnloadedLayerEntry entry = Assert.Single(layers.UnloadedLayers);
            layers.RemoveUnloaded(entry);
            Assert.Empty(layers.UnloadedLayers);

            layers.RestoreUnloaded(entry);

            Assert.Same(entry, Assert.Single(layers.UnloadedLayers));
            string savedPath = Path.Combine(DataDirectory, "saved-after-restore.json");
            layers.Save(savedPath);
            MLayerCollection saved = MLayerCollection.FromFile(savedPath);
            Assert.Equal(["好图层A", "坏图层B", "好图层C"], saved.Select(p => p.Name));
        }

        [Fact]
        public async Task LoadAsync_Twice_DoesNotAccumulateLoadErrors()
        {
            MapLayerCollection layers = new MapLayerCollection { FolderPaths = Paths };
            await LoadIntoAsync(layers, $$"""
                {"Layers":[
                    {"Name":"坏图层一","SourceName":"{{MissingSourceName}}"},
                    {"Name":"坏图层二","SourceName":"{{MissingSourceName}}"}
                ]}
                """);
            Assert.Equal(2, layers.LoadErrors.Count);

            // 模拟“重新加载工程”：同一个实例再跑一遍，上一轮的失败结果不能带进新结果
            await LoadIntoAsync(layers, $$"""
                {"Layers":[
                    {"Name":"坏图层一","SourceName":"{{MissingSourceName}}"},
                    {"Name":"坏图层二","SourceName":"{{MissingSourceName}}"}
                ]}
                """);

            Assert.Equal(2, layers.LoadErrors.Count);
            Assert.Equal([0, 1], layers.UnloadedLayers.Select(p => p.Index).ToArray());
        }

        [Fact]
        public async Task Clear_ClearsUnloadedLayers()
        {
            MapLayerCollection layers = await LoadLayersAsync($$"""
                {"Layers":[{"Name":"坏图层","SourceName":"{{MissingSourceName}}"}]}
                """);
            Assert.Single(layers.UnloadedLayers);
            Assert.Single(layers.LoadErrors);

            layers.Clear();

            Assert.Empty(layers.UnloadedLayers);
            Assert.Empty(layers.LoadErrors);
        }

        [Fact]
        public async Task UnloadedLayers_IsLiveObservableCollection()
        {
            MapLayerCollection layers = new MapLayerCollection { FolderPaths = Paths };
            List<NotifyCollectionChangedAction> actions = new List<NotifyCollectionChangedAction>();
            ((INotifyCollectionChanged)layers.UnloadedLayers).CollectionChanged +=
                (sender, e) => actions.Add(e.Action);

            await LoadIntoAsync(layers, $$"""
                {"Layers":[{"Name":"坏图层","SourceName":"{{MissingSourceName}}"}]}
                """);
            UnloadedLayerEntry entry = Assert.Single(layers.UnloadedLayers);
            layers.RemoveUnloaded(entry);

            // 集合会发通知：加载失败产生 Add、删占位产生 Remove
            Assert.Contains(NotifyCollectionChangedAction.Add, actions);
            Assert.Contains(NotifyCollectionChangedAction.Remove, actions);
        }

        /// <summary>
        /// 写 layers.json 然后跑一次真实的加载链路。
        /// </summary>
        private static async Task<MapLayerCollection> LoadLayersAsync(string layersJson)
        {
            MapLayerCollection layers = new MapLayerCollection { FolderPaths = Paths };
            await LoadIntoAsync(layers, layersJson);
            return layers;
        }

        /// <summary>
        /// 把 <paramref name="layersJson"/> 写盘并在给定实例上跑一次加载（同一个实例可重复调用，模拟重载工程）。
        /// </summary>
        private static async Task LoadIntoAsync(MapLayerCollection layers, string layersJson)
        {
            await File.WriteAllTextAsync(Path.Combine(DataDirectory, "layers.json"), layersJson);
            await layers.LoadAsync(new ELayerCollection());
        }

        /// <summary>
        /// 建一张真实的空表当“能正常加载的图层”数据源。
        /// </summary>
        private static async Task<string> CreateTableAsync()
        {
            await MobileGeodatabase.InitializeAsync(DataDirectory);
            string tableName = "Table_" + Guid.NewGuid().ToString("N");
            await MobileGeodatabase.CreateMgdbLayerAsync(GeometryType.Point, tableName, fields: []);
            return tableName;
        }
    }
}
