using CommunityToolkit.Mvvm.Input;
using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 属性表：加载要素、分页、选页与“选择该要素”。
    /// </summary>
    /// <remarks>
    /// 表头与表体的布局、列宽、横向滚动都在视图里（属于控件操作）；
    /// 这里只提供数据、页码状态与命令，所以同一套分页逻辑能被单测覆盖。
    /// 加载与选页的提示走 <see cref="IDialogService"/> / <see cref="ILoadingService"/>，不碰 MAUI 的页面。
    /// </remarks>
    public sealed class AttributeTableViewModel : MobileViewModelBase
    {
        /// <summary>
        /// 默认每页条数。
        /// </summary>
        public const int DefaultItemsPerPage = 50;

        private readonly IMapLayerInfo layer;

        private readonly IList<Feature> features;

        private readonly IDialogService dialog;

        private readonly ILoadingService loading;

        private readonly Action<Feature> selectFeature;

        private IReadOnlyList<FeatureAttributeCollection> attributes = Array.Empty<FeatureAttributeCollection>();

        private IReadOnlyList<FeatureAttributeCollection> currentPageItems = Array.Empty<FeatureAttributeCollection>();

        private bool hasLoaded;

        private int currentPage = 1;

        private int itemsPerPage = DefaultItemsPerPage;

        private int totalPages;

        /// <param name="layer">属性表对应的图层。</param>
        /// <param name="features">要显示的要素；为 null 时查询图层全部要素。</param>
        /// <param name="dialog">提示与选页动作表。</param>
        /// <param name="loading">加载时的遮罩。</param>
        /// <param name="selectFeature">“选择”按钮要触发的动作（由视图注入，内部做地图选中与关闭对话框）。</param>
        public AttributeTableViewModel(
            IMapLayerInfo layer,
            IList<Feature> features,
            IDialogService dialog,
            ILoadingService loading,
            Action<Feature> selectFeature)
        {
            this.layer = layer ?? throw new ArgumentNullException(nameof(layer));
            this.features = features;
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.loading = loading ?? throw new ArgumentNullException(nameof(loading));
            this.selectFeature = selectFeature ?? throw new ArgumentNullException(nameof(selectFeature));

            NextPageCommand = new RelayCommand(NextPage);
            PreviousPageCommand = new RelayCommand(PreviousPage);
            GoToPageCommand = new AsyncRelayCommand(ShowPageSelectionAsync);
            SelectFeatureCommand = new RelayCommand<Feature>(feature =>
            {
                if (feature != null)
                {
                    this.selectFeature(feature);
                }
            });
        }

        /// <summary>
        /// 是否没有任何要素（视图用来显示“没有可显示的要素”）。加载完成前恒为 false，避免加载中先闪一下空提示。
        /// </summary>
        public bool IsEmpty => hasLoaded && attributes.Count == 0;

        /// <summary>
        /// 表头字段。
        /// </summary>
        public IReadOnlyList<FieldInfo> Fields => layer.Fields;

        /// <summary>
        /// 当前页的要素属性集合。
        /// </summary>
        public IReadOnlyList<FeatureAttributeCollection> CurrentPageItems
        {
            get => currentPageItems;
            private set => SetProperty(ref currentPageItems, value);
        }

        /// <summary>
        /// 当前页码（从 1 开始）。
        /// </summary>
        public int CurrentPage
        {
            get => currentPage;
            private set
            {
                if (SetProperty(ref currentPage, value))
                {
                    OnPropertyChanged(nameof(CurrentPageDisplay));
                    OnPropertyChanged(nameof(HasPreviousPage));
                    OnPropertyChanged(nameof(HasNextPage));
                }
            }
        }

        /// <summary>
        /// 页码显示文案。
        /// </summary>
        public string CurrentPageDisplay => $"{CurrentPage}/{TotalPages}";

        /// <summary>
        /// 是否可以翻到上一页。
        /// </summary>
        public bool HasPreviousPage => CurrentPage > 1;

        /// <summary>
        /// 是否可以翻到下一页。
        /// </summary>
        public bool HasNextPage => CurrentPage < TotalPages;

        /// <summary>
        /// 每页条数。
        /// </summary>
        public int ItemsPerPage
        {
            get => itemsPerPage;
            set
            {
                if (value <= 0 || !SetProperty(ref itemsPerPage, value))
                {
                    return;
                }
                UpdatePagination();
            }
        }

        /// <summary>
        /// 每页条数可选项。
        /// </summary>
        public IReadOnlyList<int> PageSizeOptions { get; } = new[] { 10, 20, 50, 100, 200, 500, 1000 };

        /// <summary>
        /// 下一页。
        /// </summary>
        public IRelayCommand NextPageCommand { get; }

        /// <summary>
        /// 上一页。
        /// </summary>
        public IRelayCommand PreviousPageCommand { get; }

        /// <summary>
        /// 弹出页码选择。
        /// </summary>
        public IAsyncRelayCommand GoToPageCommand { get; }

        /// <summary>
        /// 选中某一行对应的要素。
        /// </summary>
        public IRelayCommand<Feature> SelectFeatureCommand { get; }

        /// <summary>
        /// 总页数。
        /// </summary>
        public int TotalPages
        {
            get => totalPages;
            private set
            {
                if (SetProperty(ref totalPages, value))
                {
                    OnPropertyChanged(nameof(CurrentPageDisplay));
                    OnPropertyChanged(nameof(HasPreviousPage));
                    OnPropertyChanged(nameof(HasNextPage));
                }
            }
        }

        /// <summary>
        /// 加载属性表。失败时已弹出提示，调用方负责收起对话框。
        /// </summary>
        /// <returns>true 表示加载成功。</returns>
        public async Task<bool> LoadAsync()
        {
            IsBusy = true;
            IDisposable handle = null;
            try
            {
                handle = loading.Begin("正在加载属性表");

                IList<Feature> source = features;
                if (source == null)
                {
                    source = (await layer.QueryFeaturesAsync(new QueryParameters())).ToList();
                }

                attributes = source.Select(feature => FeatureAttributeCollection.FromFeature(layer, feature)).ToList();
                hasLoaded = true;
                OnPropertyChanged(nameof(IsEmpty));
                UpdatePagination();
                return true;
            }
            catch (Exception ex)
            {
                await dialog.ShowErrorAsync(ex.Message, null, "加载属性失败");
                return false;
            }
            finally
            {
                handle?.Dispose();
                IsBusy = false;
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        private void NextPage()
        {
            if (!HasNextPage)
            {
                return;
            }
            CurrentPage++;
            UpdateCurrentPageItems();
        }

        private void PreviousPage()
        {
            if (!HasPreviousPage)
            {
                return;
            }
            CurrentPage--;
            UpdateCurrentPageItems();
        }

        private async Task ShowPageSelectionAsync()
        {
            if (TotalPages <= 1)
            {
                return;
            }

            // 选项下标与页码一一对应（下标 0 是第 1 页），比原实现“拼字符串再解析回来”少一次出错机会。
            IReadOnlyList<string> pageOptions = Enumerable.Range(1, TotalPages)
                .Select(page => $"第 {page} 页")
                .ToList();

            int selectedIndex = await dialog.ShowActionSheetAsync("选择页码", pageOptions);
            if (selectedIndex < 0)
            {
                return;
            }

            CurrentPage = selectedIndex + 1;
            UpdateCurrentPageItems();
        }

        private void UpdateCurrentPageItems()
        {
            if (attributes.Count == 0)
            {
                CurrentPageItems = Array.Empty<FeatureAttributeCollection>();
                return;
            }

            int startIndex = (CurrentPage - 1) * ItemsPerPage;
            if (startIndex >= attributes.Count)
            {
                // 每页条数/数据量刚变过时页码可能越界，钳回最后一页，避免空表。
                CurrentPage = Math.Max(1, TotalPages);
                startIndex = (CurrentPage - 1) * ItemsPerPage;
            }

            CurrentPageItems = attributes.Skip(startIndex).Take(ItemsPerPage).ToList();
        }

        private void UpdatePagination()
        {
            if (attributes.Count == 0)
            {
                TotalPages = 0;
                CurrentPage = 1;
                CurrentPageItems = Array.Empty<FeatureAttributeCollection>();
                return;
            }

            TotalPages = (int)Math.Ceiling((double)attributes.Count / ItemsPerPage);
            CurrentPage = 1;
            UpdateCurrentPageItems();
        }
    }
}
