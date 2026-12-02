using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels;
using MapBoard.Query;
using System.Collections.Generic;
using System.Linq;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 后四个样板对话框的 ViewModel。
    /// </summary>
    public class MoreDialogViewModelTests
    {
        private static LayerInfo CreateLayer(params FieldInfo[] fields)
        {
            return new LayerInfo() { Name = "测试图层", Fields = fields };
        }

        private static FieldInfo TextField(string name) => new FieldInfo(name, name, FieldInfoType.Text);

        [Fact]
        public void ItemsErrors_EmptyCollectionHasZeroCount()
        {
            ItemsOperationErrorsViewModel vm = new ItemsOperationErrorsViewModel("加载失败", []);

            Assert.Equal("加载失败", vm.Title);
            Assert.Equal(0, vm.Count);
            Assert.True(vm.Validate());
        }

        [Fact]
        public void ItemsErrors_CountFollowsCollection()
        {
            var errors = new List<ItemsOperationError>()
            {
                new ItemsOperationError("图层A", new System.Exception("坏了")),
                new ItemsOperationError("图层B", new System.Exception("也坏了")),
            };

            ItemsOperationErrorsViewModel vm = new ItemsOperationErrorsViewModel("加载失败", errors);

            Assert.Equal(2, vm.Count);
            Assert.Same(errors, vm.Errors);
        }

        [Fact]
        public void QuerySqlBuilder_InitializeAddsSingleFirstItem()
        {
            QuerySqlBuilderViewModel vm = new QuerySqlBuilderViewModel(CreateLayer(TextField("A"), TextField("B")));
            vm.Initialize();

            SqlWhereClauseItem item = Assert.Single(vm.Items);
            Assert.True(item.IsFirstItem);
            Assert.Equal("A", item.Field?.Name);
        }

        [Fact]
        public void QuerySqlBuilder_AddConditionAppendsNonFirstItem()
        {
            QuerySqlBuilderViewModel vm = new QuerySqlBuilderViewModel(CreateLayer(TextField("A")));
            vm.Initialize();

            vm.AddCondition();

            Assert.Equal(2, vm.Items.Count);
            Assert.False(vm.Items[1].IsFirstItem);
            Assert.Equal(SqlLogicalOperator.And, vm.Items[1].LogicalOperator);
        }

        [Fact]
        public void QuerySqlBuilder_FirstItemCannotBeRemoved()
        {
            QuerySqlBuilderViewModel vm = new QuerySqlBuilderViewModel(CreateLayer(TextField("A")));
            vm.Initialize();

            vm.RemoveCondition(vm.Items[0]);

            Assert.Single(vm.Items);
        }

        [Fact]
        public void QuerySqlBuilder_OtherItemsCanBeRemoved()
        {
            QuerySqlBuilderViewModel vm = new QuerySqlBuilderViewModel(CreateLayer(TextField("A")));
            vm.Initialize();
            vm.AddCondition();

            vm.RemoveCondition(vm.Items[1]);

            Assert.Single(vm.Items);
        }

        [Fact]
        public void QuerySqlBuilder_BuildsSqlFromItems()
        {
            QuerySqlBuilderViewModel vm = new QuerySqlBuilderViewModel(CreateLayer(TextField("A"), TextField("B")));
            vm.Initialize();
            vm.Items[0].ValueOperator = StringSqlOperator.Include;
            vm.Items[0].Value = "甲";

            string sql = vm.BuildSql();

            Assert.False(string.IsNullOrWhiteSpace(sql));
            Assert.Contains("A", sql);
            Assert.Contains("甲", sql);
        }

        [Fact]
        public void CopyAttributes_NoFieldsSelected_IsNotConfirmable()
        {
            CopyAttributesViewModel vm = new CopyAttributesViewModel(
                CreateLayer(TextField("A")), new FakeLogger());

            Assert.False(vm.CanConfirm);
            Assert.False(vm.Validate());
            // 原来的空消息分支在界面上是一片空白，这里给一句兜底
            Assert.Equal("请检查所选的字段", vm.ErrorMessage);
        }

        [Fact]
        public void CopyAttributes_DistinctSameTypeFields_AreConfirmable()
        {
            LayerInfo layer = CreateLayer(TextField("A"), TextField("B"));
            CopyAttributesViewModel vm = new CopyAttributesViewModel(layer, new FakeLogger());

            vm.TargetField = layer.Fields[0];
            vm.SourceField = layer.Fields[1];

            Assert.True(vm.CanConfirm);
            Assert.True(vm.Validate());
            Assert.Null(vm.ErrorMessage);
        }

        [Fact]
        public void CopyAttributes_SameFieldIsRejected()
        {
            LayerInfo layer = CreateLayer(TextField("A"));
            CopyAttributesViewModel vm = new CopyAttributesViewModel(layer, new FakeLogger());

            vm.TargetField = layer.Fields[0];
            vm.SourceField = layer.Fields[0];

            Assert.False(vm.CanConfirm);
            Assert.False(vm.Validate());
        }

        [Fact]
        public void CopyAttributes_NumberToDateIsRejectedWithMessage()
        {
            LayerInfo layer = CreateLayer(
                new FieldInfo("Num", "数值", FieldInfoType.Integer),
                new FieldInfo("When", "日期", FieldInfoType.Date));
            CopyAttributesViewModel vm = new CopyAttributesViewModel(layer, new FakeLogger());

            vm.TargetField = layer.Fields[1];
            vm.SourceField = layer.Fields[0];

            Assert.False(vm.Validate());
            Assert.Equal("数值与日期之间不可互转", vm.ErrorMessage);
        }

        [Fact]
        public void CopyAttributes_ConstantTabOnlyNeedsTargetField()
        {
            LayerInfo layer = CreateLayer(TextField("A"));
            CopyAttributesViewModel vm = new CopyAttributesViewModel(layer, new FakeLogger());

            vm.TabIndex = 1;
            Assert.False(vm.CanConfirm);

            vm.TargetField = layer.Fields[0];
            Assert.True(vm.CanConfirm);
        }

        [Fact]
        public void CopyAttributes_SuccessClearsPreviousError()
        {
            LayerInfo layer = CreateLayer(TextField("A"), TextField("B"));
            CopyAttributesViewModel vm = new CopyAttributesViewModel(layer, new FakeLogger());
            vm.Validate();
            Assert.NotNull(vm.ErrorMessage);

            vm.TargetField = layer.Fields[0];
            vm.SourceField = layer.Fields[1];

            // 迁移前这里只把按钮点回来，红字一直留着
            Assert.Null(vm.ErrorMessage);
        }

        [Fact]
        public void OverlayAnalysis_NoSelectableLayers_CannotConfirm()
        {
            OverlayAnalysisViewModel vm = new OverlayAnalysisViewModel(new MapLayerCollection(), null);

            Assert.Empty(vm.Layers);
            Assert.False(vm.CanConfirm);
            Assert.False(vm.Validate());
            Assert.Equal("未指定目标图层", vm.ErrorMessage);
        }

        [Fact]
        public void OverlayAnalysis_ChangingOperationRecomputesLayers()
        {
            OverlayAnalysisViewModel vm = new OverlayAnalysisViewModel(new MapLayerCollection(), null);

            vm.Operation = OverlayAnalysisOperation.Clip;

            Assert.Equal(OverlayAnalysisOperation.Clip, vm.Operation);
            Assert.Null(vm.SelectedLayer);
            Assert.Empty(vm.Layers);
        }
    }
}


