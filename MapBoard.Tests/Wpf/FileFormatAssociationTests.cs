using MapBoard.Wpf.Program;
using Microsoft.Win32;
using System;
using Xunit;

namespace MapBoard.Tests.Wpf
{
    /// <summary>
    /// 文件关联读写：只操作测试专用的扩展名与 id，绝不碰真实的 .gpx / .mbmpkg 关联
    /// </summary>
    public class FileFormatAssociationTests
    {
        // 测试专用标识：一眼能看出是测试产生的，且被 finally 清掉
        private const string TestExtension = ".mapboard-b5-test";
        private const string TestId = "MapBoard_B5_Test_Association";

        private static void CleanUp()
        {
            try
            {
                FileFormatAssociationUtility.DeleteAssociation(TestExtension, TestId);
            }
            catch
            {
                // 清理失败不掩盖用例本身的结论
            }
            using RegistryKey classes = Registry.CurrentUser.CreateSubKey(@"Software\Classes");
            classes.DeleteSubKeyTree(TestExtension, false);
            classes.DeleteSubKeyTree(TestId, false);
        }

        [Fact]
        public void IsAssociated_ReturnsFalseWhenNothingRegistered()
        {
            CleanUp();

            Assert.False(FileFormatAssociationUtility.IsAssociated(TestExtension, TestId));
        }

        [Fact]
        public void SetAssociationThenIsAssociatedThenDelete()
        {
            CleanUp();
            try
            {
                bool changed = FileFormatAssociationUtility.SetAssociation(
                    TestExtension, TestId, "B5 测试格式", null, @"C:\test\MapBoard.exe");

                Assert.True(changed);
                Assert.True(FileFormatAssociationUtility.IsAssociated(TestExtension, TestId));

                using RegistryKey command = Registry.CurrentUser.OpenSubKey($@"Software\Classes\{TestId}\shell\open\command");
                Assert.Equal("\"C:\\test\\MapBoard.exe\" \"%1\"", command.GetValue(null) as string);

                FileFormatAssociationUtility.DeleteAssociation(TestExtension, TestId);
                Assert.False(FileFormatAssociationUtility.IsAssociated(TestExtension, TestId));
            }
            finally
            {
                CleanUp();
            }
        }

        [Fact]
        public void SetAssociationTwiceWithoutChange_ReportsNoChange()
        {
            CleanUp();
            try
            {
                Assert.True(FileFormatAssociationUtility.SetAssociation(
                    TestExtension, TestId, "B5 测试格式", null, @"C:\test\MapBoard.exe"));

                // 第二次写入同样的内容，不应报告“有改动”
                Assert.False(FileFormatAssociationUtility.SetAssociation(
                    TestExtension, TestId, "B5 测试格式", null, @"C:\test\MapBoard.exe"));
            }
            finally
            {
                CleanUp();
            }
        }

        [Fact]
        public void ExtensionWithoutLeadingDot_IsAccepted()
        {
            CleanUp();
            try
            {
                string withoutDot = TestExtension.TrimStart('.');

                Assert.True(FileFormatAssociationUtility.SetAssociation(
                    withoutDot, TestId, "B5 测试格式", null, @"C:\test\MapBoard.exe"));
                Assert.True(FileFormatAssociationUtility.IsAssociated(withoutDot, TestId));
            }
            finally
            {
                CleanUp();
            }
        }
    }
}
