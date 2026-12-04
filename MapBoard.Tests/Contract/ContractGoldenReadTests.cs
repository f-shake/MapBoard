using System;
using System.Collections.Generic;
using System.ComponentModel;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Security.Cryptography;
using MapBoard.Model;
using MapBoard.Tests.TestInfrastructure;
using Newtonsoft.Json.Linq;
using Xunit;

namespace MapBoard.Tests.Contract
{
    /// <summary>
    /// 安卓原生客户端的读取契约：C# 侧对同一份 golden 样本与 expectations.json 断言。
    ///
    /// 这些用例不测新 App，而是钉住“桌面端读出来是什么”，这样 Kotlin 侧的容错规则有唯一参照；
    /// 以后桌面模型或序列化变了，这里会先红。
    /// </summary>
    public class ContractGoldenReadTests
    {
        private static readonly string GoldenDirectory = RepositoryPaths.Combine(
            "android", "contract", "src", "test", "resources", "golden");

        private static JObject ReadExpectations()
        {
            return JObject.Parse(File.ReadAllText(Path.Combine(GoldenDirectory, "expectations.json")));
        }

        private static IEnumerable<(JObject Expectation, string Path, LayerCollection Layers)> ReadFixtures()
        {
            JObject expectations = ReadExpectations();
            foreach (JToken token in expectations["fixtures"])
            {
                JObject expectation = (JObject)token;
                string path = Path.Combine(GoldenDirectory, (string)expectation["file"]);
                Assert.True(File.Exists(path), $"缺少夹具：{path}");
                yield return (expectation, path, LayerCollection.FromFile(path));
            }
        }

        [Fact]
        public void FixturesExistWithExpectedByteLength()
        {
            foreach ((JObject expectation, string path, _) in ReadFixtures())
            {
                Assert.True(File.Exists(path), $"缺少夹具：{path}");
                Assert.Equal((long)expectation["byteLength"], new FileInfo(path).Length);
                string actualSha = Convert.ToHexString(SHA256.HashData(File.ReadAllBytes(path))).ToLowerInvariant();
                Assert.Equal((string)expectation["sha256"], actualSha);
            }
        }

        [Fact]
        public void LayerCountAndOrderMatch()
        {
            foreach ((JObject expectation, _, LayerCollection layers) in ReadFixtures())
            {
                string file = (string)expectation["file"];
                Assert.Equal((int)expectation["layerCount"], layers.Count);
                Assert.Equal((int)expectation["selectedIndex"], layers.SelectedIndex);
                Assert.Equal(
                    expectation["layerNames"].Select(p => (string)p),
                    layers.Select(p => p.Name));
                Assert.Equal(
                    expectation["sourceNames"].Select(p => (string)p),
                    layers.Select(p => p.SourceName));
                Assert.Equal(
                    expectation["layerKeyUnion"].Select(p => (string)p).OrderBy(p => p, StringComparer.Ordinal),
                    ReadLayerKeyUnion(file).OrderBy(p => p, StringComparer.Ordinal));
            }
        }

        [Fact]
        public void FieldCountsAndFieldTypesMatch()
        {
            foreach ((JObject expectation, _, LayerCollection layers) in ReadFixtures())
            {
                int[] fieldCounts = layers.Select(p => p.Fields?.Length ?? 0).ToArray();
                Assert.Equal(expectation["fieldCounts"].Select(p => (int)p), fieldCounts);
                Assert.Equal((int)expectation["fieldTotal"], fieldCounts.Sum());

                Dictionary<string, int> actualTypes = layers
                    .SelectMany(p => p.Fields ?? Array.Empty<FieldInfo>())
                    .GroupBy(p => ((int)p.Type).ToString())
                    .ToDictionary(p => p.Key, p => p.Count());
                foreach (JProperty expected in ((JObject)expectation["fieldTypeCounts"]).Properties())
                {
                    Assert.Equal((int)expected.Value, actualTypes.GetValueOrDefault(expected.Name));
                }
            }
        }

        [Fact]
        public void VisibilityLabelsAndSymbolsMatch()
        {
            foreach ((JObject expectation, _, LayerCollection layers) in ReadFixtures())
            {
                Assert.Equal((int)expectation["layerVisibleFalse"], layers.Count(p => !p.LayerVisible));
                Assert.Equal((int)expectation["labelsNullLayers"], layers.Count(p => p.Labels == null));
                Assert.Equal((int)expectation["labelTotal"], layers.Sum(p => p.Labels?.Length ?? 0));

                int[] symbolCounts = layers.Select(p => p.Renderer?.Symbols?.Count ?? 0).ToArray();
                Assert.Equal(expectation["symbolCounts"].Select(p => (int)p), symbolCounts);
                Assert.Equal((int)expectation["symbolTotal"], symbolCounts.Sum());
            }
        }

        [Fact]
        public void ViewpointMatchesExactly()
        {
            foreach ((JObject expectation, _, LayerCollection layers) in ReadFixtures())
            {
                JObject actual = JObject.Parse(layers.MapViewExtentJson);
                JObject expected = (JObject)expectation["mapViewExtent"];
                Assert.Equal((double)expected["xmin"], (double)actual["xmin"]);
                Assert.Equal((double)expected["ymin"], (double)actual["ymin"]);
                Assert.Equal((double)expected["xmax"], (double)actual["xmax"]);
                Assert.Equal((double)expected["ymax"], (double)actual["ymax"]);
                Assert.Equal((int)expected["wkid"], (int)actual["spatialReference"]["wkid"]);
                Assert.Equal((int)expected["latestWkid"], (int)actual["spatialReference"]["latestWkid"]);
            }
        }

        [Fact]
        public void ColorStringsMatchDotNetConverter()
        {
            JObject expectations = ReadExpectations();
            foreach (JToken token in expectations["colorCases"])
            {
                JObject colorCase = (JObject)token;
                string input = (string)colorCase["input"];
                string expectedArgb = (string)colorCase["argb"];

                var color = (Color)TypeDescriptor.GetConverter(typeof(Color)).ConvertFromString(input);
                Assert.Equal(expectedArgb, color.ToArgb().ToString("X8"));
            }
        }

        private static IEnumerable<string> ReadLayerKeyUnion(string file)
        {
            JObject root = JObject.Parse(File.ReadAllText(Path.Combine(GoldenDirectory, file)));
            return root["Layers"]
                .Cast<JObject>()
                .SelectMany(p => p.Properties().Select(q => q.Name))
                .Distinct(StringComparer.Ordinal);
        }
    }
}
