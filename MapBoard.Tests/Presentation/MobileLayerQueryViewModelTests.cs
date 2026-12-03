using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Query;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="LayerQueryViewModel"/> 的契约测试：字段/运算符初值、条件行增删、
    /// 自定义 SQL 与拼接结果、错误文案，以及构造期捕获同步上下文的延迟重置路径。
    /// </summary>
    public class MobileLayerQueryViewModelTests
    {
        /// <summary>
        /// 记录 <see cref="SynchronizationContext.Post"/> 的回调，供用例手动执行。
        /// </summary>
        private sealed class RecordingSynchronizationContext : SynchronizationContext
        {
            public List<(SendOrPostCallback Callback, object State)> Posted { get; } = new();

            public override void Post(SendOrPostCallback d, object state)
            {
                Posted.Add((d, state));
            }

            public void RunAll()
            {
                foreach ((SendOrPostCallback callback, object state) in Posted.ToArray())
                {
                    callback(state);
                }
                Posted.Clear();
            }
        }

        private static MobileFakeLayer CreateLayer(params FieldInfo[] fields)
        {
            return new MobileFakeLayer
            {
                Fields = fields,
            };
        }

        /// <summary>
        /// 在“没有同步上下文”的环境里构造：生产实现捕获不到 UI 上下文时会同步重置 Picker，
        /// 单测必须落到这条路径上，否则条件行的字段与运算符会一直是默认值。
        /// </summary>
        private static LayerQueryViewModel CreateViewModel(ILayerInfo layer)
        {
            SynchronizationContext previous = SynchronizationContext.Current;
            try
            {
                SynchronizationContext.SetSynchronizationContext(null);
                return new LayerQueryViewModel(layer);
            }
            finally
            {
                SynchronizationContext.SetSynchronizationContext(previous);
            }
        }

        [Fact]
        public void Constructor_NullLayer_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => new LayerQueryViewModel(null));
        }

        [Fact]
        public void Constructor_SeedsFieldsOperatorsAndSingleFirstItem()
        {
            FieldInfo text = new FieldInfo("name", "名称", FieldInfoType.Text);
            FieldInfo number = new FieldInfo("count", "数量", FieldInfoType.Integer);
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(text, number));

            Assert.Equal(new[] { "name", "count" }, viewModel.Fields.Select(p => p.Name).ToArray());
            Assert.Equal(Enum.GetValues<SqlLogicalOperator>().Length, viewModel.SqlLogicalOperators.Count);

            SqlWhereClauseItem item = Assert.Single(viewModel.Items);
            Assert.True(item.IsFirstItem);
            Assert.Same(text, item.Field);
            Assert.Equal(SqlLogicalOperator.And, item.LogicalOperator);
            Assert.Equal(StringSqlOperator.Include, (StringSqlOperator)item.ValueOperator);
        }

        [Fact]
        public void AddConditionCommand_AppendsRowUsingFirstFieldAndAndOperator()
        {
            FieldInfo text = new FieldInfo("name", "名称", FieldInfoType.Text);
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(text));

            viewModel.AddConditionCommand.Execute(null);

            Assert.Equal(2, viewModel.Items.Count);
            SqlWhereClauseItem added = viewModel.Items[1];
            Assert.False(added.IsFirstItem);
            Assert.Same(text, added.Field);
            Assert.Equal(SqlLogicalOperator.And, added.LogicalOperator);
        }

        [Fact]
        public void RemoveItemCommand_RemovesGivenRow()
        {
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));
            viewModel.AddConditionCommand.Execute(null);
            SqlWhereClauseItem second = viewModel.Items[1];

            viewModel.RemoveItemCommand.Execute(second);

            Assert.Single(viewModel.Items);
            Assert.DoesNotContain(second, viewModel.Items);
        }

        [Fact]
        public void RemoveItemCommand_NullOrUnknownRow_DoesNothing()
        {
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));

            viewModel.RemoveItemCommand.Execute(null);
            viewModel.RemoveItemCommand.Execute(new SqlWhereClauseItem());

            Assert.Single(viewModel.Items);
        }

        [Fact]
        public void BuildSql_SingleTextCondition_UsesLikeClauseFromDefaultOperator()
        {
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));

            Assert.Equal("name LIKE '%%'", viewModel.BuildSql());

            viewModel.Items[0].Value = "abc";

            Assert.Equal("name LIKE '%abc%'", viewModel.BuildSql());
        }

        [Fact]
        public void BuildSql_TwoConditions_JoinsWithLogicalOperator()
        {
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));
            viewModel.Items[0].Value = "abc";
            viewModel.AddConditionCommand.Execute(null);
            viewModel.Items[1].Value = "def";

            string sql = viewModel.BuildSql();

            Assert.Equal("name LIKE '%abc%' AND name LIKE '%def%'", sql);
        }

        [Fact]
        public void BuildSql_UsesCustomSqlWhenUseSqlIsTrue()
        {
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));
            viewModel.UseSql = true;

            viewModel.Sql = "name = 'x'";

            Assert.Equal("name = 'x'", viewModel.BuildSql());
        }

        [Fact]
        public void BuildSql_CustomSqlNull_ReturnsNullAndReportsError()
        {
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));
            viewModel.UseSql = true;
            viewModel.Sql = "   ";

            string sql = viewModel.BuildSql();

            Assert.Null(sql);
            Assert.Equal("请输入查询SQL", viewModel.ErrorMessage);
        }

        [Fact]
        public void BuildSql_LayerWithoutFields_ReturnsNullAndReportsError()
        {
            // 图层没有字段时拼不出条件（Field 为 null），现在返回 null 并写错误文案，而不是空引用崩溃。
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer());

            string sql = viewModel.BuildSql();

            Assert.Null(sql);
            Assert.True(viewModel.HasError);
            Assert.Contains("没有可查询的字段", viewModel.ErrorMessage);
        }

        [Fact]
        public void ReportQueryError_SetsMessageAndHasErrorThenClearResets()
        {
            LayerQueryViewModel viewModel = CreateViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));

            viewModel.ReportQueryError("查询失败的原因");
            Assert.True(viewModel.HasError);
            Assert.Equal("查询失败的原因", viewModel.ErrorMessage);

            viewModel.ClearQueryError();
            Assert.False(viewModel.HasError);
            Assert.Null(viewModel.ErrorMessage);
        }

        [Fact]
        public void Constructor_WithCapturedSynchronizationContext_DefersPickerResetUntilPostRuns()
        {
            RecordingSynchronizationContext context = new RecordingSynchronizationContext();
            SynchronizationContext previous = SynchronizationContext.Current;
            LayerQueryViewModel viewModel;
            try
            {
                SynchronizationContext.SetSynchronizationContext(context);
                viewModel = new LayerQueryViewModel(CreateLayer(new FieldInfo("name", "名称", FieldInfoType.Text)));
            }
            finally
            {
                SynchronizationContext.SetSynchronizationContext(previous);
            }

            // 还没执行 Post 的回调：字段与运算符保持初始状态
            Assert.Single(context.Posted);
            SqlWhereClauseItem item = Assert.Single(viewModel.Items);
            Assert.Null(item.Field);
            Assert.Null(item.ValueOperator);

            context.RunAll();

            Assert.Same(viewModel.Fields[0], item.Field);
            Assert.Equal(SqlLogicalOperator.And, item.LogicalOperator);
        }
    }
}
