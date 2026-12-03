using MapBoard.Tests.TestInfrastructure;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.RegularExpressions;
using System.Xml.Linq;
using Xunit;

namespace MapBoard.Tests.Dependencies
{
    /// <summary>
    /// 安卓端的 MAUI 安全区约定：包裹地图的 Layout、以及由 <c>MainPage.ApplySafeArea</c> 统一补留白的容器，
    /// 都必须显式写 <c>SafeAreaEdges="None"</c>。
    /// </summary>
    /// <remarks>
    /// MAUI 10 会给默认 <c>Container</c> 的 Layout 自动补系统栏内边距。漏写时：
    /// 地图被状态栏高度顶下去、页面背景在状态栏区域露出一条色带；侧栏容器则会与
    /// <c>ApplySafeArea</c> 的 <c>SafeArea.Top</c> 叠加成双倍留白（B10.2 实测 304px 而不是 168px）。
    /// 这条约定没有编译期检查，所以用 XAML 结构断言当回归守卫。
    /// </remarks>
    public class MauiSafeAreaTests
    {
        private static readonly XNamespace Maui = "http://schemas.microsoft.com/dotnet/2021/maui";
        private static readonly XNamespace Xaml = "http://schemas.microsoft.com/winfx/2009/xaml";
        private static readonly XNamespace Map = "clr-namespace:MapBoard.Mapping";

        /// <summary>
        /// 由 <c>MainPage.ApplySafeArea</c> 统一设置 Padding 的容器，必须与 <c>safeAreaContainers</c> 一致。
        /// </summary>
        public static IEnumerable<object[]> PanelContainerNames => new[]
        {
            new object[] { "cTrack" },
            new object[] { "cSearch" },
            new object[] { "cEdit" },
            new object[] { "track" },
            new object[] { "ftp" },
            new object[] { "layer" },
            new object[] { "baseLayer" },
            new object[] { "import" },
        };

        private static XDocument LoadMauiView(string fileName)
        {
            return XDocument.Load(RepositoryPaths.Combine("MapBoard.MAUI", "Views", fileName));
        }

        private static string GetSafeAreaEdges(XElement element)
        {
            return (string)element.Attribute("SafeAreaEdges");
        }

        private static XElement FindGridByName(XDocument document, string name)
        {
            return document
                .Descendants(Maui + "Grid")
                .Single(grid => (string)grid.Attribute(Xaml + "Name") == name);
        }

        [Fact]
        public void MapPage_RootGridAndMapWrapper_DisableSafeArea()
        {
            XDocument document = LoadMauiView("MapPage.xaml");

            XElement rootGrid = FindGridByName(document, "grdMain");
            Assert.Equal("None", GetSafeAreaEdges(rootGrid));

            XElement mapView = document.Descendants(Map + "MainMapView").Single();
            XElement wrapper = mapView.Parent;

            Assert.NotNull(wrapper);
            Assert.Equal("Grid", wrapper.Name.LocalName);
            Assert.Equal("None", GetSafeAreaEdges(wrapper));
        }

        [Fact]
        public void MainPage_PageRootAndMapRow_DisableSafeArea()
        {
            XDocument document = LoadMauiView("MainPage.xaml");

            XElement page = document.Descendants(Maui + "ContentPage").Single();
            XElement rootGrid = page.Elements(Maui + "Grid").First();

            Assert.Equal("None", GetSafeAreaEdges(rootGrid));

            XElement mapRowGrid = rootGrid
                .Descendants(Maui + "Grid")
                .FirstOrDefault(grid => (string)grid.Attribute("Grid.Row") == "1");

            Assert.NotNull(mapRowGrid);
            Assert.Equal("None", GetSafeAreaEdges(mapRowGrid));
        }

        [Theory]
        [MemberData(nameof(PanelContainerNames))]
        public void MainPage_PanelContainers_DisableSafeArea(string containerName)
        {
            XDocument document = LoadMauiView("MainPage.xaml");

            // 这些容器的内外边距由 MainPage.ApplySafeArea 统一设置；若它们又吃 MAUI 的默认
            // Container 安全区，顶部会多出一个状态栏高度（B10.2 实测 304px 而不是 168px）。
            XElement container = FindGridByName(document, containerName);

            Assert.Equal("None", GetSafeAreaEdges(container));
        }

        [Fact]
        public void MainPage_SafeAreaContainerList_MatchesXaml()
        {
            XDocument document = LoadMauiView("MainPage.xaml");

            string code = System.IO.File.ReadAllText(
                RepositoryPaths.Combine("MapBoard.MAUI", "Views", "MainPage.xaml.cs"));
            Match match = Regex.Match(code, @"safeAreaContainers\s*=\s*\[([^\]]+)\]");
            Assert.True(match.Success, "在 MainPage.xaml.cs 里找不到 safeAreaContainers 的初始化语句");

            string[] codeNames = match.Groups[1].Value
                .Split(',')
                .Select(name => name.Trim())
                .Where(name => name.Length > 0)
                .OrderBy(name => name, StringComparer.Ordinal)
                .ToArray();

            string[] xamlNames = document
                .Descendants(Maui + "Grid")
                .Select(grid => (string)grid.Attribute(Xaml + "Name"))
                .Where(name => !string.IsNullOrEmpty(name))
                .OrderBy(name => name, StringComparer.Ordinal)
                .ToArray();

            string[] testNames = PanelContainerNames
                .Select(item => (string)item[0])
                .OrderBy(name => name, StringComparer.Ordinal)
                .ToArray();

            Assert.Equal(codeNames, testNames);

            // safeAreaContainers 里的名字必须真的出现在 MainPage.xaml 中（防止改名后测试静默失效）
            foreach (string name in codeNames)
            {
                Assert.Contains(name, xamlNames);
            }
        }
    }
}
