using System;
using System.IO;
using System.IO.Compression;
using System.Linq;

namespace MapBoard.Tests.TestInfrastructure
{
    /// <summary>
    /// 地图包（.mbmpkg）夹具：全部在测试运行时生成，仓库里不放二进制样本。
    /// </summary>
    public static class PackageFixtures
    {
        public const string MgdbEntryName = "layers.geodatabase";

        /// <summary>合法的移动地理数据库包</summary>
        public static string CreateValidMgdbPackage(string directory, string layersJson = null)
        {
            return CreateZipPackage(directory, "valid-mgdb.mbmpkg", zip =>
            {
                AddText(zip, "layers.json", layersJson ?? LayersJsonFixtures.TwoLayers);
                AddBytes(zip, MgdbEntryName, [1, 2, 3, 4]);
            });
        }

        /// <summary>合法的旧版 Shapefile 包（图层名与 .shp 文件名对应）</summary>
        public static string CreateValidShapefilePackage(string directory)
        {
            return CreateZipPackage(directory, "valid-shp.mbmpkg", zip =>
            {
                AddText(zip, "layers.json", LayersJsonFixtures.TwoLayers);
                AddBytes(zip, "图层A.shp", [9, 9]);
                AddBytes(zip, "图层B.shp", [8, 8]);
            });
        }

        /// <summary>缺 layers.json 的包</summary>
        public static string CreatePackageWithoutLayersJson(string directory)
        {
            return CreateZipPackage(directory, "no-layers-json.mbmpkg", zip =>
            {
                AddBytes(zip, MgdbEntryName, [1, 2, 3]);
            });
        }

        /// <summary>layers.json 损坏的包</summary>
        public static string CreatePackageWithCorruptLayersJson(string directory)
        {
            return CreateZipPackage(directory, "corrupt-layers-json.mbmpkg", zip =>
            {
                AddText(zip, "layers.json", "{ 这不是合法的 JSON");
                AddBytes(zip, MgdbEntryName, [1, 2, 3]);
            });
        }

        /// <summary>图层缺数据源的包（既没有 gdb，也没有对应 .shp）</summary>
        public static string CreatePackageMissingDataSource(string directory)
        {
            return CreateZipPackage(directory, "missing-source.mbmpkg", zip =>
            {
                AddText(zip, "layers.json", LayersJsonFixtures.OneLayerMissingSource);
                AddBytes(zip, "图层A.shp", [7, 7]);
            });
        }

        /// <summary>截断的包（只保留原 zip 的前 1/3 字节）</summary>
        public static string CreateTruncatedPackage(string directory)
        {
            string fullPath = CreateZipPackage(directory, "full.mbmpkg", zip =>
            {
                AddText(zip, "layers.json", LayersJsonFixtures.TwoLayers);
                AddBytes(zip, MgdbEntryName, new byte[4096]);
            });
            byte[] bytes = File.ReadAllBytes(fullPath);
            string truncatedPath = Path.Combine(directory, "truncated.mbmpkg");
            File.WriteAllBytes(truncatedPath, bytes.Take(bytes.Length / 3).ToArray());
            return truncatedPath;
        }

        /// <summary>0 字节的包</summary>
        public static string CreateEmptyPackage(string directory)
        {
            string path = Path.Combine(directory, "empty.mbmpkg");
            File.WriteAllBytes(path, []);
            return path;
        }

        /// <summary>含路径穿越条目的包（解压时应被拒绝）</summary>
        public static string CreatePackageWithTraversalEntry(string directory)
        {
            return CreateZipPackage(directory, "traversal.mbmpkg", zip =>
            {
                AddText(zip, "layers.json", LayersJsonFixtures.TwoLayers);
                AddText(zip, "../evil.txt", "应该被拒绝");
            });
        }

        public static string CreateZipPackage(string directory, string fileName, Action<ZipArchive> fill)
        {
            Directory.CreateDirectory(directory);
            string path = Path.Combine(directory, fileName);
            using FileStream stream = File.Create(path);
            using var zip = new ZipArchive(stream, ZipArchiveMode.Create, leaveOpen: false);
            fill(zip);
            return path;
        }

        private static void AddText(ZipArchive zip, string entryName, string content)
        {
            ZipArchiveEntry entry = zip.CreateEntry(entryName);
            using StreamWriter writer = new StreamWriter(entry.Open());
            writer.Write(content);
        }

        private static void AddBytes(ZipArchive zip, string entryName, byte[] content)
        {
            ZipArchiveEntry entry = zip.CreateEntry(entryName);
            using Stream stream = entry.Open();
            stream.Write(content, 0, content.Length);
        }
    }
}
