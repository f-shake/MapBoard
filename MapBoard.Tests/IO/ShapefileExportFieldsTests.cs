using System;
using System.Collections.Generic;
using MapBoard.IO.Formats;
using MapBoard.Model;
using Xunit;
using FieldInfo = MapBoard.Model.FieldInfo;

namespace MapBoard.Tests.IO
{
    /// <summary>
    /// 导出 shapefile 前整理字段表的规则（B3 期间从 <c>ExportFeatureTableAsync</c> 抽出的等价逻辑）：
    /// 排除 ID 字段、字段名截断到 10 个字符、时间戳降级为日期、截断后重名报错。
    /// </summary>
    public class ShapefileExportFieldsTests
    {
        [Fact]
        public void BuildExportFields_ExcludesIdFields()
        {
            FieldInfo[] source =
            [
                new FieldInfo("OBJECTID", "对象ID", FieldInfoType.Integer),
                new FieldInfo("id", "标识", FieldInfoType.Integer),
                new FieldInfo("FID", "要素ID", FieldInfoType.Integer),
                new FieldInfo("Name", "名称", FieldInfoType.Text),
            ];

            List<FieldInfo> fields = Shapefile.BuildExportFields(source);

            Assert.Single(fields);
            Assert.Equal("Name", fields[0].Name);
        }

        [Fact]
        public void BuildExportFields_TruncatesNameToTenCharacters()
        {
            List<FieldInfo> fields = Shapefile.BuildExportFields(
                [new FieldInfo("ABCDEFGHIJKLMNOP", "长名", FieldInfoType.Text)]);

            Assert.Single(fields);
            Assert.Equal("ABCDEFGHIJ", fields[0].Name);
        }

        [Fact]
        public void BuildExportFields_KeepsDisplayName()
        {
            List<FieldInfo> fields = Shapefile.BuildExportFields(
                [new FieldInfo("Name", "名称（显示名）", FieldInfoType.Text)]);

            Assert.Equal("名称（显示名）", fields[0].DisplayName);
        }

        [Fact]
        public void BuildExportFields_DowngradesDateTimeToDate()
        {
            List<FieldInfo> fields = Shapefile.BuildExportFields(
                [new FieldInfo("Stamp", "时间戳", FieldInfoType.DateTime)]);

            Assert.Equal(FieldInfoType.Date, fields[0].Type);
        }

        [Fact]
        public void BuildExportFields_ThrowsWhenTruncatedNamesCollide()
        {
            var exception = Assert.Throws<Exception>(() => Shapefile.BuildExportFields(
            [
                new FieldInfo("ABCDEFGHIJK", "甲", FieldInfoType.Text),
                new FieldInfo("ABCDEFGHIJL", "乙", FieldInfoType.Text),
            ]));

            Assert.Contains("截断至长度10后的字段名存在重复", exception.Message);
        }

        [Fact]
        public void BuildExportFields_EmptyInput_ReturnsEmptyList()
        {
            Assert.Empty(Shapefile.BuildExportFields([]));
        }
    }
}
