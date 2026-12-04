using System;
using System.IO;
using System.Linq;
using System.Text.RegularExpressions;
using MapBoard.Tests.TestInfrastructure;
using Xunit;

namespace MapBoard.Tests.ReleaseGuards
{
    /// <summary>
    /// 安卓端构建源码的守卫：版本号必须来自 Directory.Build.props，包名与 wrapper 不能漂移，
    /// 根 .gitignore 不能把 Gradle 的 src/debug 源集静默吃掉。
    /// </summary>
    public class AndroidVersionSourceTests
    {
        private static readonly string AndroidRoot = RepositoryPaths.Combine("android");

        private static string Read(string relativePath)
        {
            string path = Path.Combine(AndroidRoot, relativePath);
            Assert.True(File.Exists(path), $"缺少文件：{path}");
            return File.ReadAllText(path);
        }

        [Fact]
        public void AppBuildScriptReadsVersionFromDirectoryBuildProps()
        {
            string script = Read(Path.Combine("app", "build.gradle.kts"));
            Assert.Contains("Directory.Build.props", script, StringComparison.Ordinal);
            Assert.Contains("MapBoardReleaseVersion", script, StringComparison.Ordinal);
            Assert.Contains("MapBoardVersionCode", script, StringComparison.Ordinal);

            // 不允许把版本号抄进 Gradle 脚本
            string props = File.ReadAllText(RepositoryPaths.Combine("Directory.Build.props"));
            string version = Regex.Match(props, @"<MapBoardReleaseVersion>([^<]+)</MapBoardReleaseVersion>").Groups[1].Value;
            string versionCode = Regex.Match(props, @"<MapBoardVersionCode>([^<]+)</MapBoardVersionCode>").Groups[1].Value;
            Assert.False(string.IsNullOrEmpty(version), "Directory.Build.props 里没读到 MapBoardReleaseVersion");
            Assert.False(string.IsNullOrEmpty(versionCode), "Directory.Build.props 里没读到 MapBoardVersionCode");
            Assert.Contains("versionCode = mapBoardVersionCode", script, StringComparison.Ordinal);
            Assert.DoesNotContain($"\"{version}\"", script, StringComparison.Ordinal);
            // versionCode 在 Gradle 里是数字字面量，要单独挡裸数字
            Assert.DoesNotMatch($@"\b{Regex.Escape(versionCode)}\b", script);
        }

        [Fact]
        public void PackageNameAndDebugSuffixAreStable()
        {
            string script = Read(Path.Combine("app", "build.gradle.kts"));
            Assert.Contains("namespace = \"com.fshake.mapboard\"", script, StringComparison.Ordinal);
            Assert.Contains("applicationId = \"com.fshake.mapboard\"", script, StringComparison.Ordinal);
            Assert.Contains("applicationIdSuffix = \".debug\"", script, StringComparison.Ordinal);
        }

        [Fact]
        public void WrapperIsPinnedToExpectedGradle()
        {
            string properties = Read(Path.Combine("gradle", "wrapper", "gradle-wrapper.properties"));
            Assert.Contains("gradle-8.14.3-bin.zip", properties, StringComparison.Ordinal);
            Assert.Contains("validateDistributionUrl=true", properties, StringComparison.Ordinal);
        }

        [Fact]
        public void AndroidGitIgnoreReIncludesGradleSourceSets()
        {
            string gitignore = Read(".gitignore");
            string[] lines = gitignore.Replace("\r\n", "\n").Split('\n');
            // 目录级否定才真正生效（只写 /** 时 git 仍判 ignored），且必须放在 android/.gitignore
            Assert.Contains(lines, line => line.Trim() == "!app/src/debug/");
            Assert.Contains(lines, line => line.Trim() == "!app/src/debug/**");
            Assert.Contains(lines, line => line.Trim() == "!app/src/release/");
            Assert.Contains(lines, line => line.Trim() == "!app/src/release/**");
        }

        [Fact]
        public void LocalPropertiesIsGitIgnored()
        {
            string androidIgnore = Read(".gitignore");
            string[] lines = androidIgnore.Replace("\r\n", "\n").Split('\n');
            Assert.Contains(lines, line => line.Trim() == "local.properties");
        }

        [Fact]
        public void SettingsHasFourModulesAndEsriRepository()
        {
            string settings = Read("settings.gradle.kts");
            foreach (string module in new[] { ":contract", ":domain", ":data", ":app" })
            {
                Assert.Contains(module, settings, StringComparison.Ordinal);
            }
            Assert.Contains("esri.jfrog.io/artifactory/arcgis", settings, StringComparison.Ordinal);
        }
    }
}
