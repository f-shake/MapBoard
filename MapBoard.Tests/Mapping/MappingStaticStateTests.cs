using MapBoard.Tests.TestInfrastructure;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using Xunit;

namespace MapBoard.Tests.Mapping
{
    /// <summary>
    /// 地图层不许再有“进程级静态可变态”。
    /// 原来的两个 <c>static List</c> 实例表与 <c>static BoardTask</c> 是内存泄漏链的起点：
    /// 窗口关掉后视图仍被静态表引用，ArcGIS 原生资源跟着一起留着。
    /// </summary>
    /// <remarks>
    /// 这里扫的是源码而不是程序集：测试工程不引用 <c>MapBoard.UI</c>（它是 WinExe），
    /// 扫源码同样能在 CI/本机稳定复现，并且能指出是哪一行。
    /// </remarks>
    public class MappingStaticStateTests
    {
        /// <summary>
        /// 被视为“可变静态状态”的声明形态。
        /// </summary>
        private static readonly Regex MutableStaticField = new Regex(
            @"^\s*(private|public|internal|protected)\s+static\s+(readonly\s+)?(System\.Collections\.Generic\.)?(List|Dictionary|HashSet|SortedSet|ConcurrentDictionary|ConcurrentQueue|ObservableCollection)\s*<",
            RegexOptions.Compiled);

        /// <summary>
        /// 视图类型与任务状态的静态字段（B7 之前的三处病灶）。
        /// </summary>
        private static readonly Regex ForbiddenStaticField = new Regex(
            @"^\s*(private|public|internal|protected)\s+static\s+(readonly\s+)?(MainMapView|GpxMapView|BoardTask)\s+\w+",
            RegexOptions.Compiled);

        [Fact]
        public void MappingSources_HaveNoStaticMutableState()
        {
            string directory = RepositoryPaths.Combine("MapBoard.UI", "Mapping");
            Assert.True(Directory.Exists(directory), "找不到 MapBoard.UI/Mapping 目录：" + directory);

            List<string> violations = new List<string>();
            foreach (string file in Directory.EnumerateFiles(directory, "*.cs", SearchOption.AllDirectories))
            {
                string[] lines = File.ReadAllLines(file);
                for (int i = 0; i < lines.Length; i++)
                {
                    if (MutableStaticField.IsMatch(lines[i]) || ForbiddenStaticField.IsMatch(lines[i]))
                    {
                        violations.Add($"{Path.GetFileName(file)}:{i + 1}: {lines[i].Trim()}");
                    }
                }
            }

            Assert.Empty(violations);
        }

        [Fact]
        public void MappingSources_DoNotExposeInstanceLists()
        {
            // 静态实例列表改成注册表之后，地图层不应再出现 Instances 属性
            Regex instanceListProperty = new Regex(@"static\s+IReadOnlyList<[^>]+>\s+Instances", RegexOptions.Compiled);

            List<string> hits = Directory
                .EnumerateFiles(RepositoryPaths.Combine("MapBoard.UI", "Mapping"), "*.cs", SearchOption.AllDirectories)
                .Where(p => instanceListProperty.IsMatch(File.ReadAllText(p)))
                .Select(Path.GetFileName)
                .ToList();

            Assert.Empty(hits);
        }
    }
}
