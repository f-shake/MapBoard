using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="AttributeTableViewModel"/> 的契约测试：加载初值/空状态/失败路径、
    /// 每页条数边界、总页数与当前页数据、翻页命令与页码选择、选择要素命令。
    /// </summary>
    /// <remarks>
    /// 分页需要往 <c>attributes</c> 里填若干条 <see cref="FeatureAttributeCollection"/>。
    /// 生产数据的来源是真实 Esri <c>Feature</c>（只有内部构造函数，测试工程造不出来），
    /// 所以这里用“空属性集合”注入私有字段，只验证分页算法本身，不依赖 ArcGIS 运行时。
    /// </remarks>
    public class MobileAttributeTableViewModelTests
    {
        private static MobileFakeLayer CreateLayer()
        {
            return new MobileFakeLayer
            {
                Fields =
                [
                    new FieldInfo("name", "名称", FieldInfoType.Text),
                ],
            };
        }

        private static AttributeTableViewModel CreateViewModel(
            IList<Feature> features,
            NoopDialogService dialogs = null,
            FakeLoadingService loading = null,
            Action<Feature> selectFeature = null)
        {
            return new AttributeTableViewModel(
                CreateLayer(),
                features,
                dialogs ?? new NoopDialogService(),
                loading ?? new FakeLoadingService(),
                selectFeature ?? (_ => { }));
        }

        /// <summary>
        /// 往 VM 里注入指定条数的属性集合，并用“先改每页条数、注入、再改回”触发真实的分页重算。
        /// 注入走私有字段是因为生产侧的属性集合只能由 Esri 要素生成，而 B11 不引入真实地理数据库。
        /// </summary>
        private static AttributeTableViewModel CreateViewModelWithItems(
            int itemCount, int itemsPerPage, NoopDialogService dialogs = null)
        {
            AttributeTableViewModel viewModel = CreateViewModel(Array.Empty<Feature>(), dialogs: dialogs);
            int firstItemsPerPage = itemsPerPage == 100 ? 50 : 100;
            viewModel.ItemsPerPage = firstItemsPerPage;

            List<FeatureAttributeCollection> items = new List<FeatureAttributeCollection>();
            for (int i = 0; i < itemCount; i++)
            {
                items.Add(FeatureAttributeCollection.Empty(CreateLayer()));
            }

            // 注意：currentPageItems 的字段类型相同，只能按属性名定位 attributes 字段
            System.Reflection.FieldInfo attributesField = typeof(AttributeTableViewModel)
                .GetField("attributes", System.Reflection.BindingFlags.Instance | System.Reflection.BindingFlags.NonPublic);
            Assert.NotNull(attributesField);
            attributesField.SetValue(viewModel, items);

            viewModel.ItemsPerPage = itemsPerPage;
            return viewModel;
        }

        [Fact]
        public void Constructor_NullArguments_Throw()
        {
            MobileFakeLayer layer = CreateLayer();
            NoopDialogService dialogs = new NoopDialogService();
            FakeLoadingService loading = new FakeLoadingService();

            Assert.Throws<ArgumentNullException>(() => new AttributeTableViewModel(null, Array.Empty<Feature>(), dialogs, loading, _ => { }));
            Assert.Throws<ArgumentNullException>(() => new AttributeTableViewModel(layer, Array.Empty<Feature>(), null, loading, _ => { }));
            Assert.Throws<ArgumentNullException>(() => new AttributeTableViewModel(layer, Array.Empty<Feature>(), dialogs, null, _ => { }));
            Assert.Throws<ArgumentNullException>(() => new AttributeTableViewModel(layer, Array.Empty<Feature>(), dialogs, loading, null));
        }

        [Fact]
        public void InitialState_PageOneOfZeroPagesAndNotMarkedEmptyBeforeLoad()
        {
            AttributeTableViewModel viewModel = CreateViewModel(Array.Empty<Feature>());

            Assert.False(viewModel.IsEmpty);
            Assert.Equal(1, viewModel.CurrentPage);
            Assert.Equal(0, viewModel.TotalPages);
            Assert.Equal("1/0", viewModel.CurrentPageDisplay);
            Assert.False(viewModel.HasPreviousPage);
            Assert.False(viewModel.HasNextPage);
            Assert.Empty(viewModel.CurrentPageItems);
            Assert.Equal(50, viewModel.ItemsPerPage);
            Assert.Equal(50, AttributeTableViewModel.DefaultItemsPerPage);
            Assert.Equal(new[] { 10, 20, 50, 100, 200, 500, 1000 }, viewModel.PageSizeOptions.ToArray());
        }

        [Fact]
        public void Fields_ExposeLayerFieldsForHeader()
        {
            AttributeTableViewModel viewModel = CreateViewModel(Array.Empty<Feature>());

            Assert.Equal("name", Assert.Single(viewModel.Fields).Name);
        }

        [Fact]
        public async Task LoadAsync_NoFeatures_SucceedsAsEmptyTable()
        {
            FakeLoadingService loading = new FakeLoadingService();
            AttributeTableViewModel viewModel = CreateViewModel(Array.Empty<Feature>(), loading: loading);

            bool result = await viewModel.LoadAsync();

            Assert.True(result);
            Assert.True(viewModel.IsEmpty);
            Assert.Equal(0, viewModel.TotalPages);
            Assert.Equal(1, viewModel.CurrentPage);
            Assert.Empty(viewModel.CurrentPageItems);
            Assert.False(viewModel.HasNextPage);
            Assert.Equal(1, loading.BeginCount);
            Assert.Equal(1, loading.DisposeCount);
            Assert.False(viewModel.IsBusy);
        }

        [Fact]
        public async Task LoadAsync_FeatureReadFails_ShowsErrorAndReturnsFalse()
        {
            NoopDialogService dialogs = new NoopDialogService();
            FakeLoadingService loading = new FakeLoadingService();
            AttributeTableViewModel viewModel = CreateViewModel(new List<Feature> { null }, dialogs: dialogs, loading: loading);

            bool result = await viewModel.LoadAsync();

            Assert.False(result);
            Assert.NotEmpty(dialogs.Errors);
            Assert.Equal(1, loading.DisposeCount);
            Assert.False(viewModel.IsBusy);
        }

        [Fact]
        public async Task LoadAsync_WhenQueryReturnsNull_ShowsErrorAndReturnsFalse()
        {
            MobileFakeLayer layer = CreateLayer();
            NoopDialogService dialogs = new NoopDialogService();
            AttributeTableViewModel viewModel = new AttributeTableViewModel(
                layer, null, dialogs, new FakeLoadingService(), _ => { });

            bool result = await viewModel.LoadAsync();

            Assert.False(result);
            Assert.NotEmpty(dialogs.Errors);
            Assert.False(viewModel.IsBusy);
        }

        [Theory]
        [InlineData(0)]
        [InlineData(-1)]
        [InlineData(-50)]
        public void ItemsPerPage_NonPositive_IsIgnored(int value)
        {
            AttributeTableViewModel viewModel = CreateViewModel(Array.Empty<Feature>());

            viewModel.ItemsPerPage = value;

            Assert.Equal(50, viewModel.ItemsPerPage);
        }

        [Fact]
        public void ItemsPerPage_Positive_UpdatesPagination()
        {
            AttributeTableViewModel viewModel = CreateViewModelWithItems(25, 50);

            viewModel.ItemsPerPage = 10;

            Assert.Equal(10, viewModel.ItemsPerPage);
            Assert.Equal(3, viewModel.TotalPages);
            Assert.Equal(1, viewModel.CurrentPage);
            Assert.Equal(10, viewModel.CurrentPageItems.Count);
        }

        [Fact]
        public void ZeroItems_HasZeroPagesAndNoNextPage()
        {
            AttributeTableViewModel viewModel = CreateViewModelWithItems(0, 50);

            Assert.Equal(0, viewModel.TotalPages);
            Assert.Equal(1, viewModel.CurrentPage);
            Assert.Empty(viewModel.CurrentPageItems);
            Assert.False(viewModel.HasNextPage);
            Assert.False(viewModel.HasPreviousPage);
        }

        [Fact]
        public void SingleItem_HasOnePage()
        {
            AttributeTableViewModel viewModel = CreateViewModelWithItems(1, 50);

            Assert.Equal(1, viewModel.TotalPages);
            Assert.Single(viewModel.CurrentPageItems);
            Assert.False(viewModel.HasNextPage);
            Assert.False(viewModel.HasPreviousPage);
        }

        [Fact]
        public void ExactlyOnePageBoundary_HasNoNextPage()
        {
            AttributeTableViewModel viewModel = CreateViewModelWithItems(50, 50);

            Assert.Equal(1, viewModel.TotalPages);
            Assert.Equal(50, viewModel.CurrentPageItems.Count);
            Assert.False(viewModel.HasNextPage);
        }

        [Fact]
        public void CrossPage_NextAndPreviousCommandsWalkAllPages()
        {
            AttributeTableViewModel viewModel = CreateViewModelWithItems(120, 50);

            Assert.Equal(3, viewModel.TotalPages);
            Assert.Equal(1, viewModel.CurrentPage);
            Assert.Equal(50, viewModel.CurrentPageItems.Count);
            Assert.False(viewModel.HasPreviousPage);
            Assert.True(viewModel.HasNextPage);

            viewModel.NextPageCommand.Execute(null);
            Assert.Equal(2, viewModel.CurrentPage);
            Assert.Equal("2/3", viewModel.CurrentPageDisplay);
            Assert.Equal(50, viewModel.CurrentPageItems.Count);
            Assert.True(viewModel.HasPreviousPage);

            viewModel.NextPageCommand.Execute(null);
            Assert.Equal(3, viewModel.CurrentPage);
            Assert.Equal(20, viewModel.CurrentPageItems.Count);
            Assert.False(viewModel.HasNextPage);

            // 最后一页再点下一页不越界
            viewModel.NextPageCommand.Execute(null);
            Assert.Equal(3, viewModel.CurrentPage);

            viewModel.PreviousPageCommand.Execute(null);
            Assert.Equal(2, viewModel.CurrentPage);

            // 第 1 页再点上一页不越界
            viewModel.PreviousPageCommand.Execute(null);
            viewModel.PreviousPageCommand.Execute(null);
            Assert.Equal(1, viewModel.CurrentPage);
        }

        [Fact]
        public async Task GoToPageCommand_ShowsPageOptionsAndJumpsToSelection()
        {
            NoopDialogService dialogs = new NoopDialogService { ActionSheetResult = 2 };
            AttributeTableViewModel viewModel = CreateViewModelWithItems(120, 50, dialogs);

            await viewModel.GoToPageCommand.ExecuteAsync(null);

            Assert.Equal("选择页码", dialogs.LastActionSheetTitle);
            Assert.Equal(new[] { "第 1 页", "第 2 页", "第 3 页" }, dialogs.LastActionSheetOptions.ToArray());
            Assert.Equal(3, viewModel.CurrentPage);
            Assert.Equal(20, viewModel.CurrentPageItems.Count);
        }

        [Fact]
        public async Task GoToPageCommand_Cancelled_StaysOnCurrentPage()
        {
            NoopDialogService dialogs = new NoopDialogService { ActionSheetResult = -1 };
            AttributeTableViewModel viewModel = CreateViewModelWithItems(2, 1, dialogs);

            await viewModel.GoToPageCommand.ExecuteAsync(null);

            Assert.Equal(1, viewModel.CurrentPage);
        }

        [Fact]
        public async Task GoToPageCommand_WhenOnlyOnePage_DoesNotShowActionSheet()
        {
            NoopDialogService dialogs = new NoopDialogService();
            AttributeTableViewModel viewModel = CreateViewModel(Array.Empty<Feature>(), dialogs: dialogs);
            await viewModel.LoadAsync();

            await viewModel.GoToPageCommand.ExecuteAsync(null);

            Assert.Equal(0, dialogs.ActionSheetCallCount);
        }

        [Fact]
        public void SelectFeatureCommand_NullFeature_DoesNothing()
        {
            Feature selected = null;
            AttributeTableViewModel viewModel = CreateViewModel(
                Array.Empty<Feature>(), selectFeature: feature => selected = feature);

            viewModel.SelectFeatureCommand.Execute(null);

            Assert.Null(selected);
        }

        [Fact]
        public async Task LoadAsync_WhenFeaturesProvided_DoesNotQueryLayer()
        {
            // 传入空要素列表时走“使用传入列表”的分支，不调用图层的 QueryFeaturesAsync
            // （假图层的 QueryFeaturesAsync 返回 null，一旦被调用会走失败路径）
            AttributeTableViewModel viewModel = CreateViewModel(Array.Empty<Feature>());

            bool result = await viewModel.LoadAsync();

            Assert.True(result);
            Assert.True(viewModel.IsEmpty);
        }
    }
}
