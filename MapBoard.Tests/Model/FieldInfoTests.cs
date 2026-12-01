using MapBoard.Model;
using System;
using Xunit;

namespace MapBoard.Tests.Model
{
    /// <summary>
    /// 字段类型兼容性与字段名合法性。这两处决定“导入的数据能不能进库”，
    /// 也决定图层的 layers.json 里字段定义是否合法，属于数据安全路径上的纯逻辑。
    /// </summary>
    public class FieldInfoTests
    {
        [Fact]
        public void IsCompatibleType_NullValue_IsAlwaysCompatible()
        {
            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.Integer, null, out object value));
            Assert.Null(value);
        }

        [Theory]
        [InlineData(1L, 1L)]
        [InlineData(1.0, 1L)]
        [InlineData("42", 42L)]
        public void IsCompatibleType_Integer_AcceptsIntegralValues(object input, long expected)
        {
            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.Integer, input, out object value));
            Assert.Equal(expected, value);
        }

        [Theory]
        [InlineData("abc")]
        [InlineData(true)]
        public void IsCompatibleType_Integer_RejectsNonNumeric(object input)
        {
            Assert.False(FieldInfo.IsCompatibleType(FieldInfoType.Integer, input, out _));
        }

        [Theory]
        [InlineData(1.5)]
        [InlineData(2)]
        [InlineData("3.25")]
        public void IsCompatibleType_Float_AcceptsNumbers(object input)
        {
            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.Float, input, out object value));
            Assert.IsType<double>(value);
        }

        [Fact]
        public void IsCompatibleType_Float_RejectsNonNumeric()
        {
            Assert.False(FieldInfo.IsCompatibleType(FieldInfoType.Float, "不是数字", out _));
        }

        [Fact]
        public void IsCompatibleType_Date_ConvertsDateTimeToDateOnly()
        {
            var time = new DateTime(2026, 12, 1, 15, 30, 0);

            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.Date, time, out object value));
            Assert.Equal(new DateOnly(2026, 12, 1), value);
        }

        [Fact]
        public void IsCompatibleType_Date_ParsesIsoString()
        {
            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.Date, "2026-12-01", out object value));
            Assert.Equal(new DateOnly(2026, 12, 1), value);
        }

        [Fact]
        public void IsCompatibleType_Date_RejectsNonDate()
        {
            Assert.False(FieldInfo.IsCompatibleType(FieldInfoType.Date, "不是日期", out _));
        }

        [Fact]
        public void IsCompatibleType_DateTime_KeepsTimePart()
        {
            var time = new DateTime(2026, 12, 1, 15, 30, 0);

            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.DateTime, time, out object value));
            Assert.Equal(time, value);
        }

        [Fact]
        public void IsCompatibleType_DateTime_RejectsNonDate()
        {
            Assert.False(FieldInfo.IsCompatibleType(FieldInfoType.DateTime, "不是日期", out _));
        }

        [Fact]
        public void IsCompatibleType_Text_ConvertsEverythingToString()
        {
            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.Text, 12, out object number));
            Assert.Equal("12", number);

            Assert.True(FieldInfo.IsCompatibleType(FieldInfoType.Text, "abc", out object text));
            Assert.Equal("abc", text);
        }

        [Theory]
        [InlineData("Name", true)]
        [InlineData("_private", true)]
        [InlineData("Name2", true)]
        [InlineData("名字", false)]
        [InlineData("2Name", false)]
        [InlineData("Name-2", false)]
        [InlineData("Name 2", false)]
        public void IsValidFieldName_MatchesAsciiIdentifierRule(string name, bool expected)
        {
            Assert.Equal(expected, FieldInfo.IsValidFieldName(name));
        }

        [Fact]
        public void IsValidFieldName_RejectsOverlongName()
        {
            string name = "A" + new string('a', FieldInfo.MaxFieldNameLength);

            Assert.False(FieldInfo.IsValidFieldName(name));
        }

        [Theory]
        [InlineData(null)]
        [InlineData("")]
        [InlineData("   ")]
        public void IsValidFieldName_RejectsEmptyName(string name)
        {
            // ThrowIfNullOrWhiteSpace 对 null 抛 ArgumentNullException（其基类仍是 ArgumentException），
            // 所以用 ThrowsAny 而不是精确类型断言
            Assert.ThrowsAny<ArgumentException>(() => FieldInfo.IsValidFieldName(name));
        }

        [Fact]
        public void InstanceIsCompatibleType_UsesFieldType()
        {
            var field = new FieldInfo("Age", "年龄", FieldInfoType.Integer);

            Assert.True(field.IsCompatibleType("18", out object value));
            Assert.Equal(18L, value);
        }

        [Fact]
        public void Clone_CopiesFieldDefinition()
        {
            var field = new FieldInfo("Age", "年龄", FieldInfoType.Integer);

            var clone = (FieldInfo)field.Clone();

            Assert.Equal(field.Name, clone.Name);
            Assert.Equal(field.DisplayName, clone.DisplayName);
            Assert.Equal(field.Type, clone.Type);
        }
    }
}
