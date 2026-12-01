using MapBoard.IO;
using MapBoard.Tests.TestInfrastructure;
using System;
using System.IO;
using Xunit;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// D02/D03 的文件级动作：回滚点（改名换位）与损坏文件隔离。
    /// </summary>
    public class ProjectFileSafetyTests
    {
        [Fact]
        public void Quarantine_KeepsContentAndRenamesFile()
        {
            using var directory = new TestDirectory();
            string originalPath = directory.CreateFile("layers.geodatabase", "坏掉的数据库内容");

            string quarantinedPath = ProjectFileSafety.Quarantine(originalPath);

            Assert.False(File.Exists(originalPath));
            Assert.True(File.Exists(quarantinedPath));
            Assert.Equal("坏掉的数据库内容", File.ReadAllText(quarantinedPath));
            Assert.StartsWith("layers.geodatabase.corrupt-", Path.GetFileName(quarantinedPath));
            Assert.Equal(directory.Path, Path.GetDirectoryName(quarantinedPath));
        }

        [Fact]
        public void Quarantine_RepeatedCalls_ProducesUniqueNames()
        {
            using var directory = new TestDirectory();
            string firstOriginal = directory.CreateFile("layers.json", "第一次");
            string firstQuarantined = ProjectFileSafety.Quarantine(firstOriginal);
            string secondOriginal = directory.CreateFile("layers.json", "第二次");
            string secondQuarantined = ProjectFileSafety.Quarantine(secondOriginal);

            Assert.NotEqual(firstQuarantined, secondQuarantined);
            Assert.True(File.Exists(firstQuarantined));
            Assert.True(File.Exists(secondQuarantined));
            Assert.Equal("第一次", File.ReadAllText(firstQuarantined));
            Assert.Equal("第二次", File.ReadAllText(secondQuarantined));
        }

        [Fact]
        public void Quarantine_MissingFile_Throws()
        {
            using var directory = new TestDirectory();
            _ = Assert.Throws<FileNotFoundException>(
                () => ProjectFileSafety.Quarantine(directory.GetPath("不存在.geodatabase")));
        }

        [Fact]
        public void CreateRollbackPoint_MissingSource_DoesNotCreatePoint()
        {
            using var directory = new TestDirectory();
            string rollbackPath = ProjectFileSafety.CreateRollbackPoint(directory.GetPath("layers.geodatabase"));
            Assert.Null(rollbackPath);
        }

        [Fact]
        public void CreateRollbackPoint_RenamesFileAndKeepsContent()
        {
            using var directory = new TestDirectory();
            string originalPath = directory.CreateFile("layers.geodatabase", "原始内容");

            string rollbackPath = ProjectFileSafety.CreateRollbackPoint(originalPath);

            Assert.NotNull(rollbackPath);
            Assert.False(File.Exists(originalPath));
            Assert.True(File.Exists(rollbackPath));
            Assert.StartsWith("layers.geodatabase.rollback-", Path.GetFileName(rollbackPath));
            Assert.Equal("原始内容", File.ReadAllText(rollbackPath));
        }

        [Fact]
        public void RestoreAfterFailedReplace_RecoversOriginalBytes()
        {
            using var directory = new TestDirectory();
            string originalPath = directory.CreateFile("layers.geodatabase", "导入前的原始内容");
            byte[] originalBytes = File.ReadAllBytes(originalPath);

            // 模拟导入：先建回滚点，再落一个“新库”，然后模拟失败
            string rollbackPath = ProjectFileSafety.CreateRollbackPoint(originalPath);
            File.WriteAllBytes(originalPath, [0xFF, 0x00, 0x13]);
            ProjectFileSafety.RestoreRollbackPoint(rollbackPath, originalPath);

            Assert.Equal(originalBytes, File.ReadAllBytes(originalPath));
            Assert.False(File.Exists(rollbackPath));
        }

        [Fact]
        public void Restore_OverwritesBrokenTargetFile()
        {
            using var directory = new TestDirectory();
            string originalPath = directory.CreateFile("layers.geodatabase", "原始内容");
            string rollbackPath = ProjectFileSafety.CreateRollbackPoint(originalPath);
            // 替换阶段留下的残file
            File.WriteAllText(originalPath, "半截的新库");

            ProjectFileSafety.RestoreRollbackPoint(rollbackPath, originalPath);

            Assert.Equal("原始内容", File.ReadAllText(originalPath));
        }

        [Fact]
        public void CommitRollbackPoint_DeletesBackupFile()
        {
            using var directory = new TestDirectory();
            string originalPath = directory.CreateFile("layers.geodatabase", "原始内容");
            string rollbackPath = ProjectFileSafety.CreateRollbackPoint(originalPath);
            File.WriteAllText(originalPath, "新库");

            ProjectFileSafety.CommitRollbackPoint(rollbackPath);

            Assert.False(File.Exists(rollbackPath));
            Assert.Equal("新库", File.ReadAllText(originalPath));
        }

        [Fact]
        public void Restore_MissingRollbackPoint_Throws()
        {
            using var directory = new TestDirectory();
            _ = Assert.Throws<FileNotFoundException>(() =>
                ProjectFileSafety.RestoreRollbackPoint(
                    directory.GetPath("layers.geodatabase.rollback-不存在"),
                    directory.GetPath("layers.geodatabase")));
        }
    }
}
