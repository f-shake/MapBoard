using MapBoard.Tests.TestInfrastructure;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using Xunit;

namespace MapBoard.Tests.ReleaseGuards
{
    /// <summary>
    /// B12 发布卫生守卫：安装脚本的编码/路径/权限、MSIX 与过期手册的清理结果。
    /// </summary>
    public class ReleaseHygieneTests
    {
        private const string InstallerScriptPath = "installer.nsi";
        private const string BuildScriptPath = "build.ps1";

        [Fact]
        public void InstallerScript_IsUtf8WithBom()
        {
            byte[] bytes = File.ReadAllBytes(RepositoryPaths.Combine(InstallerScriptPath));
            Assert.True(bytes.Length >= 3, "installer.nsi 为空");
            Assert.True(bytes[0] == 0xEF && bytes[1] == 0xBB && bytes[2] == 0xBF,
                "installer.nsi 必须是 UTF-8 带 BOM（NSIS 3 的 Unicode 构建依赖它正确识别中文）");
        }

        [Fact]
        public void InstallerScript_DeclaresUnicodeAndAdmin()
        {
            string text = ReadInstallerScript();
            Assert.Contains("Unicode true", text, StringComparison.Ordinal);
            Assert.Contains("RequestExecutionLevel admin", text, StringComparison.Ordinal);
        }

        [Fact]
        public void InstallerScript_PayloadMatchesBuildScriptOutput()
        {
            string installer = ReadInstallerScript();

            Match publish = Regex.Match(installer, @"!define\s+PUBLISH_DIR\s+""(?<path>[^""]+)""");
            Assert.True(publish.Success, "installer.nsi 找不到 PUBLISH_DIR 定义");
            Assert.Equal(@"Generation\Publish", publish.Groups["path"].Value, StringComparer.OrdinalIgnoreCase);

            Match payload = Regex.Match(installer, @"!define\s+PAYLOAD_DIR\s+""(?<path>[^""]+)""");
            Assert.True(payload.Success, "installer.nsi 找不到 PAYLOAD_DIR 定义");
            // 安装包固定用自包含变体（用户机无需装 .NET）：目录名写死在 PUBLISH_DIR 之下，避免改错变体
            Assert.Equal(@"${PUBLISH_DIR}\WPF_Contained", payload.Groups["path"].Value, StringComparer.OrdinalIgnoreCase);

            // File /r 必须引用 PAYLOAD_DIR，不能写死别的目录或旧的 WPF\bin
            Match fileDirective = Regex.Match(installer, @"(?m)^\s*File\s+/r\s+""(?<source>[^""]+)""");
            Assert.True(fileDirective.Success, "installer.nsi 找不到 File /r 指令");
            Assert.Equal(@"${PAYLOAD_DIR}\*.*", fileDirective.Groups["source"].Value, StringComparer.OrdinalIgnoreCase);
            Assert.DoesNotContain(@"WPF\bin", installer, StringComparison.OrdinalIgnoreCase);

            // 该目录必须确实是 build.ps1 会发布的变体之一，且自包含变体必须真的在发布清单里
            IReadOnlyList<string> publishedDirectories = ReadPublishDirectories();
            Assert.Contains("WPF_Contained", publishedDirectories, StringComparer.OrdinalIgnoreCase);
        }

        [Fact]
        public void InstallerScript_HasFileVersionInfo()
        {
            string text = ReadInstallerScript();
            Assert.Contains("VIProductVersion \"${PRODUCT_VERSION}.0\"", text, StringComparison.Ordinal);
            Assert.Contains("VIAddVersionKey \"ProductVersion\" \"${PRODUCT_VERSION}\"", text, StringComparison.Ordinal);
        }

        [Fact]
        public void InstallerScript_WritesRegistryIn64BitView()
        {
            // 安装器是 32 位进程，默认写 WOW6432Node；64 位程序要能被 shell 找到，App Paths/卸载项必须写 64 位视图。
            string text = ReadInstallerScript();
            Assert.Contains("SetRegView 64", text, StringComparison.Ordinal);
            Assert.DoesNotContain("SetOverwrite ifnewer", text, StringComparison.Ordinal);
        }

        [Fact]
        public void InstallerScript_FinishPageRunsExecutable()
        {
            string text = ReadInstallerScript();
            Match run = Regex.Match(text, @"!define\s+MUI_FINISHPAGE_RUN\s+""(?<target>[^""]+)""");
            Assert.True(run.Success, "installer.nsi 找不到 MUI_FINISHPAGE_RUN 定义");
            Assert.EndsWith(".exe", run.Groups["target"].Value, StringComparison.OrdinalIgnoreCase);
            // 安装器已提权，完成页直接运行会让程序继承管理员令牌（拖放会被 UIPI 拦），默认不勾选
            Assert.Contains("MUI_FINISHPAGE_RUN_NOTCHECKED", text, StringComparison.Ordinal);
        }

        [Fact]
        public void InstallerScript_ChecksVcRuntime()
        {
            Assert.Contains(@"VC\Runtimes\x64", ReadInstallerScript(), StringComparison.Ordinal);
        }

        [Fact]
        public void MsixProject_IsRemoved()
        {
            Assert.False(Directory.Exists(RepositoryPaths.Combine("MapBoard.Package")),
                "MapBoard.Package 目录应已删除（B12 起不再发布 MSIX）");

            string solution = File.ReadAllText(RepositoryPaths.Combine("地图画板.sln"));
            Assert.DoesNotContain("MapBoard.Package", solution, StringComparison.Ordinal);
        }

        [Fact]
        public void ObsoleteManual_IsRemoved()
        {
            Assert.False(File.Exists(RepositoryPaths.Combine("操作说明文档.docx")),
                "操作说明文档.docx 应已删除（严重滞后，B12 起以 README 为准）");
        }

        [Fact]
        public void BuildScript_CopiesExtensionDllsIntoPublishDirectories()
        {
            // 单文件发布会把扩展 DLL 打进 exe，而扩展加载器按程序目录 glob 找文件；
            // 若构建脚本不再拷贝，扩展会静默失效（B12 实测踩过）。
            string text = File.ReadAllText(RepositoryPaths.Combine(BuildScriptPath));
            Assert.Contains("Extension.*.dll", text, StringComparison.Ordinal);
            Assert.Contains("Copy-Item -Destination", text, StringComparison.Ordinal);
        }

        [Fact]
        public void InstallerScript_RestoresInstallDirectoryForUpgrade()
        {
            // NSIS 的 InstallDirRegKey 不受 SetRegView 影响（永远按 32 位视图读）；卸载项写在 64 位视图，
            // 所以覆盖安装必须在 .onInit 里显式读 InstallLocation，否则自定义目录覆盖安装会落到默认目录。
            string text = ReadInstallerScript();
            // 不能再用 InstallDirRegKey 指令（注释里提及它不算），否则自定义目录覆盖安装会落到默认目录
            Assert.False(
                Regex.IsMatch(text, @"(?m)^\s*InstallDirRegKey\b"),
                "installer.nsi 不应再使用 InstallDirRegKey 指令（它按 32 位视图读取，取不到 64 位视图的卸载项）");
            Assert.Contains(
                "WriteRegStr ${PRODUCT_UNINST_ROOT_KEY} \"${PRODUCT_UNINST_KEY}\" \"InstallLocation\" \"$INSTDIR\"",
                text,
                StringComparison.Ordinal);
            Assert.Contains("ReadRegStr $2 HKLM \"${PRODUCT_UNINST_KEY}\" \"InstallLocation\"", text, StringComparison.Ordinal);
        }

        private static string ReadInstallerScript()
        {
            return File.ReadAllText(RepositoryPaths.Combine(InstallerScriptPath));
        }

        private static IReadOnlyList<string> ReadPublishDirectories()
        {
            string buildScript = File.ReadAllText(RepositoryPaths.Combine(BuildScriptPath));
            return Regex.Matches(buildScript, @"Publish-WPF\s+""[^""]+""\s+""Generation/Publish/(?<dir>[^""]+)""")
                .Select(match => match.Groups["dir"].Value)
                .ToList();
        }
    }
}
