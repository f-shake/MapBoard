using MapBoard.Model;
using MapBoard.Query;
using System;
using Xunit;

namespace MapBoard.Tests.Query
{
    /// <summary>
    /// SQL WHERE 子句拼接（QuerySqlBuilder）。纯字符串逻辑，不连数据库，
    /// 决定“按属性查询”生成的条件是否正确、值里的单引号是否会被注入破坏。
    /// </summary>
    public class QuerySqlBuilderTests
    {
        [Fact]
        public void Build_SecondItemWithNullLogicalOperator_TreatsAsAnd()
        {
            var first = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.EqualTo, "a");
            var second = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.EqualTo, "b");
            second.LogicalOperator = null;

            Assert.Equal("Name = 'a' AND Name = 'b'", QuerySqlBuilder.Build(new[] { first, second }));
        }

        [Fact]
        public void LogicalOperator_NullWriteBack_PreservesPreviousValue()
        {
            var item = new SqlWhereClauseItem { LogicalOperator = SqlLogicalOperator.Or };

            item.LogicalOperator = null;

            Assert.Equal(SqlLogicalOperator.Or, item.LogicalOperator);
        }

        private static SqlWhereClauseItem CreateItem(FieldInfoType type, string name, System.Enum @operator, string value)
        {
            var item = new SqlWhereClauseItem
            {
                Field = new FieldInfo(name, name, type),
            };
            item.ValueOperator = @operator;
            item.Value = value;
            return item;
        }

        [Fact]
        public void Build_EmptyOrNullList_ReturnsEmptyString()
        {
            Assert.Equal(string.Empty, QuerySqlBuilder.Build(null));
            Assert.Equal(string.Empty, QuerySqlBuilder.Build(Array.Empty<SqlWhereClauseItem>()));
        }

        [Fact]
        public void Build_NumberEqualTo_UsesPlainComparison()
        {
            var item = CreateItem(FieldInfoType.Integer, "Age", NumberSqlOperator.EqualTo, "18");

            Assert.Equal("Age = 18", QuerySqlBuilder.Build(new[] { item }));
        }

        [Theory]
        [InlineData(NumberSqlOperator.NotEqualTo, "<>")]
        [InlineData(NumberSqlOperator.GreaterThan, ">")]
        [InlineData(NumberSqlOperator.LessThan, "<")]
        [InlineData(NumberSqlOperator.GreaterThanOrEqual, ">=")]
        [InlineData(NumberSqlOperator.LessThanOrEqual, "<=")]
        public void Build_NumberOperators_MapToSqlSymbols(NumberSqlOperator @operator, string symbol)
        {
            var item = CreateItem(FieldInfoType.Integer, "Age", @operator, "18");

            Assert.Equal($"Age {symbol} 18", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_StringInclude_UsesLikePattern()
        {
            var item = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.Include, "张");

            Assert.Equal("Name LIKE '%张%'", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_StringStartWith_UsesTrailingWildcardOnly()
        {
            var item = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.StartWith, "张");

            Assert.Equal("Name LIKE '张%'", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_StringWithSingleQuote_EscapesByDoubling()
        {
            var item = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.EqualTo, "O'Brien");

            Assert.Equal("Name = 'O''Brien'", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_StringIsNull_EmitsIsNull()
        {
            var item = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.IsNull, null);

            Assert.Equal("Name IS NULL", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_StringIsNotNull_EmitsIsNotNull()
        {
            var item = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.IsNotNull, null);

            Assert.Equal("Name IS NOT NULL", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_NumberIsNull_EmitsIsNull()
        {
            var item = CreateItem(FieldInfoType.Integer, "Age", NumberSqlOperator.IsNull, null);

            Assert.Equal("Age IS NULL", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_DateTimeBefore_UsesTimestampLiteral()
        {
            var item = CreateItem(FieldInfoType.DateTime, "CrtTime", DateTimeSqlOperator.Before, "2026-01-02");

            Assert.Equal("CrtTime < timestamp '2026-01-02 00:00:00'", QuerySqlBuilder.Build(new[] { item }));
        }

        [Fact]
        public void Build_MultipleItems_JoinsWithLogicalOperator()
        {
            var first = CreateItem(FieldInfoType.Integer, "Age", NumberSqlOperator.EqualTo, "18");
            var second = CreateItem(FieldInfoType.Text, "Name", StringSqlOperator.StartWith, "张");
            second.LogicalOperator = SqlLogicalOperator.Or;

            Assert.Equal("Age = 18 OR Name LIKE '张%'", QuerySqlBuilder.Build(new[] { first, second }));
        }
    }
}
