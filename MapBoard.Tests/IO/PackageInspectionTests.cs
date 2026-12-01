using MapBoard.IO;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// D01 的校验侧：导入前的只读校验必须挡下所有坏包，且不留下残留目录。
    /// </summary>
    public class PackageInspectionTests
    {
        [Fact]
        public async Task 合法的数据库包_返回图层与数据库路径()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreateValidMgdbPackage(directory.Path);

            using var inspection = await PackageInspection.InspectMapPackageAsync(packagePath);

            Assert.True(inspection.IsMobileGeodatabasePackage);
            Assert.NotNull(inspection.MgdbPath);
            Assert.True(File.Exists(inspection.MgdbPath));
            Assert.Equal(2, inspection.Layers.Count);
            Assert.Equal(["图层A", "图层B"], inspection.Layers.Select(p => p.Name));
        }

        [Fact]
        public async Task 合法的旧版Shapefile包_返回每个图层的shp路径()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreateValidShapefilePackage(directory.Path);

            using var inspection = await PackageInspection.InspectMapPackageAsync(packagePath);

            Assert.False(inspection.IsMobileGeodatabasePackage);
            Assert.Null(inspection.MgdbPath);
            Assert.Equal(2, inspection.ShapefilePaths.Count);
            Assert.True(File.Exists(inspection.ShapefilePaths["图层A"]));
            Assert.True(File.Exists(inspection.ShapefilePaths["图层B"]));
        }

        [Fact]
        public async Task 校验失败时_不改动原包文件()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageWithCorruptLayersJson(directory.Path);
            byte[] before = File.ReadAllBytes(packagePath);
            DateTime beforeWriteTime = File.GetLastWriteTimeUtc(packagePath);

            _ = await Assert.ThrowsAsync<InvalidDataException>(() => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Equal(before, File.ReadAllBytes(packagePath));
            Assert.Equal(beforeWriteTime, File.GetLastWriteTimeUtc(packagePath));
        }

        [Fact]
        public async Task Dispose后临时目录被删除()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreateValidMgdbPackage(directory.Path);
            var inspection = await PackageInspection.InspectMapPackageAsync(packagePath);
            string tempDirectory = inspection.TempDirectory;
            Assert.True(Directory.Exists(tempDirectory));

            inspection.Dispose();

            Assert.False(Directory.Exists(tempDirectory));
        }

        [Fact]
        public async Task 缺图层配置文件的包_报错并给出明确提示()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageWithoutLayersJson(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("无法导入", exception.Message);
            Assert.Contains("layers.json", exception.Message);
        }

        [Fact]
        public async Task 截断的包_报错提示压缩包已损坏()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreateTruncatedPackage(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("无法导入", exception.Message);
            Assert.Contains("压缩包已损坏", exception.Message);
        }

        [Fact]
        public async Task 图层配置损坏的包_报错并保留内层原因()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageWithCorruptLayersJson(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("图层配置文件无法解析", exception.Message);
            Assert.Contains("layers.json", exception.InnerException?.Message ?? "");
        }

        [Fact]
        public async Task 图层缺数据源的包_报错指出图层名()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageMissingDataSource(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("没有数据源的图层", exception.Message);
            Assert.Contains(".geodatabase", exception.Message);
        }

        [Fact]
        public async Task 包内出现路径穿越条目_拒绝解压()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageWithTraversalEntry(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("无法导入", exception.Message);
            Assert.False(File.Exists(Path.Combine(directory.Path, "evil.txt")));
            Assert.False(File.Exists(Path.Combine(Path.GetDirectoryName(directory.Path), "evil.txt")));
        }

        [Fact]
        public async Task 文件不存在_报错()
        {
            using var directory = new TestDirectory();
            string missingPath = directory.GetPath("missing.mbmpkg");

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(missingPath));

            Assert.Contains("文件不存在", exception.Message);
        }

        [Fact]
        public async Task 零字节文件_报错()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreateEmptyPackage(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("文件为空", exception.Message);
        }

        [Fact]
        public async Task 图层名重复的包_报错()
        {
            using var directory = new TestDirectory();
            string layersJson = """
                {"Layers":[{"Name":"重复图层","SourceName":"T1"},{"Name":"重复图层","SourceName":"T2"}]}
                """;
            string packagePath = PackageFixtures.CreateValidMgdbPackage(directory.Path, layersJson);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("重复的图层名", exception.Message);
        }
    }
}
