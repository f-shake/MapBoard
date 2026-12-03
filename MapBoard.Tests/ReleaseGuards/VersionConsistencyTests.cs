using MapBoard.Tests.TestInfrastructure;
using System;
using System.Globalization;
using System.IO;
using System.Text.RegularExpressions;
using Xunit;

namespace MapBoard.Tests.ReleaseGuards
{
    /// <summary>
    /// B12 发布版本号守卫：四处来源必须与仓库根 Directory.Build.props 的单源一致。
    /// </summary>
    /// <remarks>
    /// 两处无法引用 MSBuild 属性（手动 AssemblyInfo 与独立编译器 NSIS 脚本），只能靠文本断言守护；
    /// 其余 .NET 工程通过 $(MapBoardReleaseVersion) 派生，这里顺带断言“派生写法没被改回字面量”。
    /// </remarks>
    public class VersionConsistencyTests
    {
        private const string PropsFileName = "Directory.Build.props";
        private const string AssemblyInfoPath = "MapBoard.UI/Properties/AssemblyInfo.cs";
        private const string UiProjectPath = "MapBoard.UI/MapBoard.UI.csproj";
        private const string MauiProjectPath = "MapBoard.MAUI/MapBoard.MAUI.csproj";
        private const string InstallerScriptPath = "installer.nsi";

        [Fact]
        public void ReleaseVersion_IsValidDateVersion()
        {
            string version = ReadReleaseVersion();
            Assert.True(IsValidDateVersion(version),
                $"发布版本号应为真实存在的 年.月.日（与 tag 风格一致、且在 2020~2100 年内），实际为 “{version}”");
        }

        [Theory]
        [InlineData("2026.12.5", true)]
        [InlineData("2026.2.5", true)]
        [InlineData("2026.2.31", false)]
        [InlineData("2026.4.31", false)]
        [InlineData("2026.13.1", false)]
        [InlineData("2026.0.1", false)]
        [InlineData("2019.12.31", false)]
        [InlineData("2026.12", false)]
        [InlineData("2026-12-05", false)]
        public void DateVersionValidator_RejectsInvalidOrOutOfRangeDates(string version, bool expected)
        {
            Assert.Equal(expected, IsValidDateVersion(version));
        }

        private static bool IsValidDateVersion(string version)
        {
            // 用真实日期解析而不是“月 1~12、日 1~31”的区间检查：2026.2.31 这种不存在的日期必须被拒。
            if (!DateTime.TryParseExact(version, "yyyy.M.d", CultureInfo.InvariantCulture, DateTimeStyles.None, out DateTime parsed))
            {
                return false;
            }
            return parsed.Year >= 2020 && parsed.Year <= 2100;
        }

        [Fact]
        public void AndroidVersionCode_MatchesReleaseVersion()
        {
            string version = ReadReleaseVersion();
            string expectedCode = BuildVersionCode(version);
            string actualCode = ReadProperty(RepositoryPaths.Combine(PropsFileName), "MapBoardVersionCode");

            Assert.Equal(expectedCode, actualCode);
        }

        [Fact]
        public void AssemblyInfo_MatchesReleaseVersion()
        {
            string expected = ReadReleaseVersion() + ".0";
            string text = File.ReadAllText(RepositoryPaths.Combine(AssemblyInfoPath));

            Assert.Contains($"[assembly: AssemblyVersion(\"{expected}\")]", text, StringComparison.Ordinal);
            Assert.Contains($"[assembly: AssemblyFileVersion(\"{expected}\")]", text, StringComparison.Ordinal);
        }

        [Fact]
        public void DotnetProjects_DeriveVersionFromSingleSource()
        {
            string uiProject = File.ReadAllText(RepositoryPaths.Combine(UiProjectPath));
            Assert.Contains("<ApplicationVersion>$(MapBoardReleaseVersion).0</ApplicationVersion>", uiProject, StringComparison.Ordinal);

            string mauiProject = File.ReadAllText(RepositoryPaths.Combine(MauiProjectPath));
            Assert.Contains("<ApplicationDisplayVersion>$(MapBoardReleaseVersion)</ApplicationDisplayVersion>", mauiProject, StringComparison.Ordinal);
            Assert.Contains("<ApplicationVersion>$(MapBoardVersionCode)</ApplicationVersion>", mauiProject, StringComparison.Ordinal);
        }

        [Fact]
        public void InstallerScript_MatchesReleaseVersion()
        {
            string expected = ReadReleaseVersion();
            string text = File.ReadAllText(RepositoryPaths.Combine(InstallerScriptPath));
            Match match = Regex.Match(text, @"(?m)^\s*!define ClientVersion\s+(?<version>[^\s;]+)\s*$");

            Assert.True(match.Success, "installer.nsi 里找不到 !define ClientVersion 行");
            Assert.Equal(expected, match.Groups["version"].Value);
        }

        private static string ReadReleaseVersion()
        {
            return ReadProperty(RepositoryPaths.Combine(PropsFileName), "MapBoardReleaseVersion");
        }

        private static string ReadProperty(string projectFile, string propertyName)
        {
            string text = File.ReadAllText(projectFile);
            Match match = Regex.Match(text, $@"<{propertyName}>(?<value>[^<]+)</{propertyName}>");
            Assert.True(match.Success, $"在 {Path.GetFileName(projectFile)} 里找不到属性 {propertyName}");
            return match.Groups["value"].Value.Trim();
        }

        private static string BuildVersionCode(string version)
        {
            string[] parts = version.Split('.');
            int year = int.Parse(parts[0], CultureInfo.InvariantCulture);
            int month = int.Parse(parts[1], CultureInfo.InvariantCulture);
            int day = int.Parse(parts[2], CultureInfo.InvariantCulture);
            return (year * 10000 + month * 100 + day).ToString(CultureInfo.InvariantCulture);
        }
    }
}
