using Esri.ArcGISRuntime.Geometry;
using MapBoard.Extension;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Common;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Panels
{
    /// <summary>
    /// POI 搜索面板的状态与搜索流程。
    /// </summary>
    /// <remarks>
    /// 取视图范围与地图选点仍由 View 完成（它们直接摸地图视图控件）；
    /// 这里只管校验、调搜索引擎、写回结果与错误文案。
    /// </remarks>
    public class SearchPanelViewModel : PanelViewModelBase
    {
        private readonly IPoiSearchService poiService;
        private readonly IMapOverlayService overlay;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        /// <summary>
        /// 可选的搜索引擎（B11.1：原来 XAML 里用 x:Static 直接取静态集合）。
        /// </summary>
        public IReadOnlyList<IPoiEngine> Engines => poiService.Engines;

        private string keyword;
        private int radius = 1000;
        private PoiInfo[] searchResult;
        private PoiInfo selectedPoi;
        private IPoiEngine selectedPoiEngine;

        public SearchPanelViewModel(
            IPoiSearchService poiService,
            IMapOverlayService overlay,
            IDialogService dialog,
            ILoggerAdapter logger,
            bool supportsMapPicking = true)
            : base(supportsMapPicking)
        {
            this.poiService = poiService ?? throw new ArgumentNullException(nameof(poiService));
            this.overlay = overlay ?? throw new ArgumentNullException(nameof(overlay));
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.logger = logger;
            selectedPoiEngine = poiService.Engines.Count > 0 ? poiService.Engines[0] : null;
        }

        /// <summary>
        /// 关键词。
        /// </summary>
        public string Keyword
        {
            get => keyword;
            set => SetProperty(ref keyword, value);
        }

        /// <summary>
        /// 搜索半径（米），限制在 100~50000。
        /// </summary>
        public int Radius
        {
            get => radius;
            set
            {
                // N6：原来的 setter 先钳制、最后又无条件赋回原值，上下限形同虚设
                int clamped = value < 100 ? 100 : value > 50000 ? 50000 : value;
                SetProperty(ref radius, clamped);
            }
        }

        /// <summary>
        /// 搜索结果。
        /// </summary>
        public PoiInfo[] SearchResult
        {
            get => searchResult;
            set => SetProperty(ref searchResult, value);
        }

        /// <summary>
        /// 当前选中的 POI。选中后在地图上高亮。
        /// </summary>
        public PoiInfo SelectedPoi
        {
            get => selectedPoi;
            set
            {
                if (SetProperty(ref selectedPoi, value))
                {
                    overlay.SelectPoi(value);
                }
            }
        }

        /// <summary>
        /// 当前使用的 POI 引擎。
        /// </summary>
        public IPoiEngine SelectedPoiEngine
        {
            get => selectedPoiEngine;
            set => SetProperty(ref selectedPoiEngine, value);
        }

        /// <summary>
        /// 以指定中心点做周边搜索。
        /// </summary>
        public async Task SearchAroundAsync(MapPoint center)
        {
            if (!await EnsureSearchableAsync())
            {
                return;
            }
            try
            {
                SearchResult = await poiService.SearchAroundAsync(SelectedPoiEngine, Keyword, center, Radius);
                await overlay.ShowPoisAsync(SearchResult);
            }
            catch (Exception ex)
            {
                logger?.Error("搜索失败", ex);
                await dialog.ShowErrorAsync(ex, "搜索失败");
            }
        }

        /// <summary>
        /// 在指定范围内搜索。
        /// </summary>
        public async Task SearchInRangeAsync(Envelope extent)
        {
            if (!await EnsureSearchableAsync())
            {
                return;
            }
            try
            {
                SearchResult = await poiService.SearchInExtentAsync(SelectedPoiEngine, Keyword, extent);
                await overlay.ShowPoisAsync(SearchResult);
            }
            catch (Exception ex)
            {
                logger?.Error("搜索失败", ex);
                await dialog.ShowErrorAsync(ex, "搜索失败");
            }
        }

        /// <summary>
        /// 清除搜索结果与地图上的 POI。
        /// </summary>
        public void Clear()
        {
            SearchResult = Array.Empty<PoiInfo>();
            overlay.ClearPois();
        }

        private async Task<bool> EnsureSearchableAsync()
        {
            if (SelectedPoiEngine == null)
            {
                await dialog.ShowErrorAsync("没有选择任何POI搜索引擎");
                return false;
            }
            if (string.IsNullOrWhiteSpace(Keyword))
            {
                await dialog.ShowErrorAsync("请输入关键词");
                return false;
            }
            return true;
        }
    }
}
