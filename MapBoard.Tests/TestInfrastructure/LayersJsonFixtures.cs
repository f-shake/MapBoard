namespace MapBoard.Tests.TestInfrastructure
{
    /// <summary>
    /// layers.json 夹具：合法与各类损坏形态（D23）。
    /// </summary>
    public static class LayersJsonFixtures
    {
        /// <summary>两个合法图层</summary>
        public const string TwoLayers = """
            {"MapViewExtentJson":null,"SelectedIndex":0,"Layers":[{"Name":"图层A","SourceName":"T1"},{"Name":"图层B","SourceName":"T2"}]}
            """;

        /// <summary>空图层数组（合法，表示没有图层）</summary>
        public const string EmptyLayers = """{"Layers":[]}""";

        /// <summary>没有 Layers 字段（合法，等价于没有图层）</summary>
        public const string NoLayersField = """{"SelectedIndex":0}""";

        /// <summary>截断的 JSON</summary>
        public const string Truncated = "{\"Layers\":[{\"Name\":\"图层A\",";

        /// <summary>完全不是 JSON</summary>
        public const string NotJson = "这不是 JSON";

        /// <summary>Layers 是对象而不是数组</summary>
        public const string LayersIsObject = """{"Layers":{"Name":"不是数组"}}""";

        /// <summary>第二个图层没有任何数据源</summary>
        public const string OneLayerMissingSource = """
            {"Layers":[{"Name":"图层A","SourceName":"T1"},{"Name":"没有数据源的图层","SourceName":"T2"}]}
            """;
    }
}
