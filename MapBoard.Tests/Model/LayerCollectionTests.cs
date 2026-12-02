using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using System.IO;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// D23：layers.json 的解析必须把“文件坏了”和“配置合法但没有图层”区分开，
    /// 坏文件抛可读的 <see cref="InvalidDataException"/>，由启动流程隔离后继续可用。
    /// </summary>
    public class LayerCollectionTests
    {
        [Fact]
        public void ValidConfig_LoadsLayersInOrder()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", LayersJsonFixtures.TwoLayers);

            LayerCollection layers = LayerCollection.FromFile(path);

            Assert.Equal(2, layers.Count);
            Assert.Equal(["图层A", "图层B"], layers.Select(p => p.Name));
            Assert.Equal(["T1", "T2"], layers.Select(p => p.SourceName));
        }

        [Fact]
        public void EmptyLayerArray_IsValidAndYieldsNoLayers()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", LayersJsonFixtures.EmptyLayers);

            LayerCollection layers = LayerCollection.FromFile(path);

            Assert.Empty(layers);
        }

        [Fact]
        public void MissingLayersField_IsValidAndYieldsNoLayers()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", LayersJsonFixtures.NoLayersField);

            LayerCollection layers = LayerCollection.FromFile(path);

            Assert.Empty(layers);
        }

        [Fact]
        public void EmptyFile_ThrowsInvalidDataExceptionWithPath()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", "");
            AssertInvalidData(path);
        }

        [Fact]
        public void TruncatedJson_ThrowsInvalidDataException()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", LayersJsonFixtures.Truncated);
            AssertInvalidData(path);
        }

        [Fact]
        public void NonJsonContent_ThrowsInvalidDataException()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", LayersJsonFixtures.NotJson);
            AssertInvalidData(path);
        }

        [Fact]
        public void LayersIsObjectNotArray_ThrowsInvalidDataException()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", LayersJsonFixtures.LayersIsObject);
            AssertInvalidData(path);
        }

        [Fact]
        public void MissingFile_ThrowsInvalidDataException()
        {
            using var directory = new TestDirectory();
            AssertInvalidData(directory.GetPath("不存在的目录/layers.json"));
        }

        [Fact]
        public void SelectedIndexIsObject_ThrowsInvalidDataException()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", """{"SelectedIndex":{"a":1},"Layers":[]}""");
            AssertInvalidData(path);
        }

        [Fact]
        public void SelectedIndexIsArray_ThrowsInvalidDataException()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", """{"SelectedIndex":[1,2],"Layers":[]}""");
            AssertInvalidData(path);
        }

        [Fact]
        public void SelectedIndexIsString_ThrowsInvalidDataException()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json", """{"SelectedIndex":"1","Layers":[]}""");
            AssertInvalidData(path);
        }

        [Fact]
        public void MapViewExtentJsonWrongType_TreatedAsMissingWithoutBreakingLoad()
        {
            using var directory = new TestDirectory();
            string path = directory.CreateFile("layers.json",
                """{"MapViewExtentJson":{"x":1},"Layers":[{"Name":"图层A","SourceName":"T1"}]}""");

            LayerCollection layers = LayerCollection.FromFile(path);

            // 视图范围只是可重新生成的状态，类型不对时不能据此判定整个工程损坏
            Assert.Null(layers.MapViewExtentJson);
            Assert.Single(layers);
            Assert.Equal("图层A", layers[0].Name);
        }

        [Fact]
        public void Save_ThenLoad_RoundTrips()
        {
            using var directory = new TestDirectory();
            string sourcePath = directory.CreateFile("layers.json", LayersJsonFixtures.TwoLayers);
            LayerCollection layers = LayerCollection.FromFile(sourcePath);
            string savedPath = directory.GetPath("saved/layers.json");

            layers.Save(savedPath);

            Assert.True(File.Exists(savedPath));
            LayerCollection reloaded = LayerCollection.FromFile(savedPath);
            Assert.Equal(2, reloaded.Count);
            Assert.Equal(["图层A", "图层B"], reloaded.Select(p => p.Name));
        }

        [Fact]
        public void Save_ReplacesExistingFileAndLeavesNoTempFile()
        {
            using var directory = new TestDirectory();
            string sourcePath = directory.CreateFile("layers.json", LayersJsonFixtures.TwoLayers);
            LayerCollection layers = LayerCollection.FromFile(sourcePath);
            directory.CreateFile("existing/layers.json", LayersJsonFixtures.EmptyLayers);
            string targetPath = directory.GetPath("existing/layers.json");

            layers.Save(targetPath);

            Assert.Equal(2, LayerCollection.FromFile(targetPath).Count);
            // 原子写用的临时文件必须清理干净
            Assert.False(File.Exists(targetPath + ".tmp"));
        }

        private static void AssertInvalidData(string path)
        {
            var exception = Assert.Throws<InvalidDataException>(() => LayerCollection.FromFile(path));
            Assert.Contains(path, exception.Message);
        }
    }
}
