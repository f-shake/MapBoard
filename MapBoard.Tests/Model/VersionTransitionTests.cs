using MapBoard.Model;
using Newtonsoft.Json.Linq;
using System;
using System.Collections.Generic;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// D11：旧版符号迁移失败时不能再静默吞掉，也不能留下半成品状态。
    /// </summary>
    public class VersionTransitionTests
    {
        private const string InvalidSymbolsJson = """{"Symbols":"这不是字典"}""";

        private const string ValidSymbolsJson = """{"Symbols":{"":{},"分类甲":{}}}""";

        [Fact]
        public void InvalidSymbols_DoesNotThrow_KeepsLayerUnchanged_AndLogs()
        {
            // 预置非空的渲染器与字段：否则“保持不变”的断言无论有没有回滚都会通过（空对空）
            var layer = new LayerInfo() { Name = "图层A" };
            layer.Fields = [new FieldInfo("原有字段", "原有", FieldInfoType.Text)];
            layer.Renderer.DefaultSymbol = new SymbolInfo();
            int originalFieldCount = layer.Fields.Length;
            List<string> errors = new List<string>();
            Action<string, Exception> original = ModelLogging.ErrorHandler;
            ModelLogging.ErrorHandler = (message, exception) => errors.Add(message);
            try
            {
                VersionTransition.V20220222_SymbolsToRenderer(JObject.Parse(InvalidSymbolsJson), layer);
            }
            finally
            {
                ModelLogging.ErrorHandler = original;
            }

            // 有痕：日志里能查到是哪一层迁移失败了
            string error = Assert.Single(errors);
            Assert.Contains("旧版符号迁移失败", error);
            Assert.Contains("图层A", error);

            // 不留半成品：渲染器和字段都还是迁移前的样子
            Assert.Null(layer.Renderer.KeyFieldName);
            Assert.Empty(layer.Renderer.Symbols);
            Assert.NotNull(layer.Renderer.DefaultSymbol);
            Assert.Equal(originalFieldCount, layer.Fields.Length);
            Assert.Equal("原有字段", layer.Fields[0].Name);
        }

        [Fact]
        public void ValidSymbols_MigratesSymbolsAndFields()
        {
            var layer = new LayerInfo() { Name = "图层A" };
            int originalFieldCount = layer.Fields.Length;

            VersionTransition.V20220222_SymbolsToRenderer(JObject.Parse(ValidSymbolsJson), layer);

            Assert.Equal("Key", layer.Renderer.KeyFieldName);
            Assert.NotNull(layer.Renderer.DefaultSymbol);
            Assert.True(layer.Renderer.Symbols.ContainsKey("分类甲"));
            Assert.Equal(originalFieldCount + 4, layer.Fields.Length);
            Assert.Contains(layer.Fields, f => f.Name == "Key");
            Assert.Contains(layer.Fields, f => f.Name == "CrtTime");
        }

        [Fact]
        public void EmptySymbols_LeavesLayerUntouched()
        {
            var layer = new LayerInfo() { Name = "图层A" };
            int originalFieldCount = layer.Fields.Length;

            VersionTransition.V20220222_SymbolsToRenderer(JObject.Parse("""{"Symbols":{}}"""), layer);

            Assert.Null(layer.Renderer.KeyFieldName);
            Assert.Equal(originalFieldCount, layer.Fields.Length);
        }

        [Fact]
        public void AlreadyHasCustomSymbols_IsNotMigratedAgain()
        {
            var layer = new LayerInfo() { Name = "图层A" };
            layer.Renderer.KeyFieldName = "已有";
            layer.Renderer.Symbols.Add("已有", new SymbolInfo());

            VersionTransition.V20220222_SymbolsToRenderer(JObject.Parse(ValidSymbolsJson), layer);

            Assert.Equal("已有", layer.Renderer.KeyFieldName);
            Assert.DoesNotContain(layer.Fields, f => f.Name == "CrtTime");
        }
    }
}
