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
        public async Task ValidGeodatabasePackage_ReturnsLayersAndMgdbPath()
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
        public async Task ValidLegacyShapefilePackage_ReturnsShpPathPerLayer()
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
        public async Task FailedInspection_DoesNotModifyPackageFile()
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
        public async Task Dispose_DeletesTempDirectory()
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
        public async Task PackageWithoutLayersJson_ThrowsWithClearMessage()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageWithoutLayersJson(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("无法导入", exception.Message);
            Assert.Contains("layers.json", exception.Message);
        }

        [Fact]
        public async Task TruncatedPackage_ThrowsCorruptedArchiveMessage()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreateTruncatedPackage(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("无法导入", exception.Message);
            Assert.Contains("压缩包已损坏", exception.Message);
        }

        [Fact]
        public async Task CorruptLayersJsonPackage_ThrowsWithInnerReason()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageWithCorruptLayersJson(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("图层配置文件无法解析", exception.Message);
            Assert.Contains("layers.json", exception.InnerException?.Message ?? "");
        }

        [Fact]
        public async Task LayerWithoutDataSourcePackage_ThrowsWithLayerName()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreatePackageMissingDataSource(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("没有数据源的图层", exception.Message);
            Assert.Contains(".geodatabase", exception.Message);
        }

        [Fact]
        public async Task PackageWithPathTraversalEntry_IsRejected()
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
        public async Task MissingPackageFile_Throws()
        {
            using var directory = new TestDirectory();
            string missingPath = directory.GetPath("missing.mbmpkg");

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(missingPath));

            Assert.Contains("文件不存在", exception.Message);
        }

        [Fact]
        public async Task ZeroBytePackage_Throws()
        {
            using var directory = new TestDirectory();
            string packagePath = PackageFixtures.CreateEmptyPackage(directory.Path);

            var exception = await Assert.ThrowsAsync<InvalidDataException>(
                () => PackageInspection.InspectMapPackageAsync(packagePath));

            Assert.Contains("文件为空", exception.Message);
        }

        [Fact]
        public async Task DuplicateLayerNamePackage_Throws()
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
