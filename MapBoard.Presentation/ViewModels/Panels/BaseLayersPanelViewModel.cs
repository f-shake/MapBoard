using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Linq;

namespace MapBoard.Presentation.ViewModels.Panels
{
    /// <summary>
    /// 底图列表面板的状态与操作。
    /// </summary>
    /// <remarks>
    /// 集合在第一次被访问时按 <see cref="Settings"/> 里的底图列表生成，<see cref="SimpleMode"/> 变化时重建：
    /// 设置由视图用对象初始化器赋值（<c>new BaseLayersPanelViewModel(...) { Settings = ... }</c>），
    /// 构造函数里拿不到它，所以不能在构造时就把列表建好。
    /// 真正只能由控件完成的操作（<c>ListView.ScrollIntoView</c>、选中项随控件同步）留在视图。
    /// </remarks>
    public class BaseLayersPanelViewModel : ViewModelBase
    {
        private readonly IBaseLayerService baseLayerService;

        private ObservableCollection<BaseLayerInfo> baseLayers;

        private BaseLayerInfo selectedItem;

        private bool simpleMode;

        /// <summary>
        /// 是否已经从设置里读过一次底图列表。
        /// </summary>
        private bool loaded;

        public BaseLayersPanelViewModel(IBaseLayerService baseLayerService)
        {
            this.baseLayerService = baseLayerService ?? throw new ArgumentNullException(nameof(baseLayerService));
        }

        /// <summary>
        /// 列表里显示的底图。完整模式下是配置里的全部底图，简单模式下只含启用的。
        /// </summary>
        public ObservableCollection<BaseLayerInfo> BaseLayers
        {
            get
            {
                EnsureLoaded();
                return baseLayers;
            }

            private set => SetProperty(ref baseLayers, value, nameof(BaseLayers));
        }

        /// <summary>
        /// 当前选中的底图。
        /// </summary>
        public BaseLayerInfo SelectedItem
        {
            get => selectedItem;
            set => SetProperty(ref selectedItem, value);
        }

        /// <summary>
        /// 当前选中的底图集合。
        /// </summary>
        /// <remarks>
        /// 列表控件是单选（<c>ListView.SelectionMode</c> 默认 <c>Single</c>），所以这里恒为 0 或 1 项；
        /// 保留它是因为设置页的删除逻辑原先按 <c>SelectedItems</c> 遍历。
        /// </remarks>
        public IReadOnlyList<BaseLayerInfo> SelectedItems =>
            selectedItem == null ? Array.Empty<BaseLayerInfo>() : new[] { selectedItem };

        /// <summary>
        /// 简单视图模式。启用时，仅显示名称、透明度、可视开关，不可拖动。
        /// </summary>
        public bool SimpleMode
        {
            get => simpleMode;
            set
            {
                if (SetProperty(ref simpleMode, value))
                {
                    // 即使此前还没被访问过，也标记为已加载：本次重建用的就是当前模式
                    loaded = true;
                    ReloadBaseLayers();
                }
            }
        }

        /// <summary>
        /// 把底图的高级设置（亮度、拉伸、渲染器等）应用到地图。异常文案写进 <see cref="ViewModelBase.ErrorMessage"/>。
        /// </summary>
        public void ApplyAdvancedStyles(BaseLayerInfo layer)
        {
            if (layer == null)
            {
                return;
            }
            try
            {
                baseLayerService.ApplyAdvancedStyles(layer);
                ClearError();
            }
            catch (Exception ex)
            {
                SetError(ex.Message);
            }
        }

        /// <summary>
        /// 按模型上的 <see cref="BaseLayerInfo.Visible"/> 设置地图中的可见性。
        /// </summary>
        public void SetVisible(BaseLayerInfo layer)
        {
            if (layer == null)
            {
                return;
            }
            baseLayerService.SetVisible(layer, layer.Visible);
        }

        /// <summary>
        /// 按模型上的 <see cref="BaseLayerInfo.Opacity"/> 设置地图中的不透明度。
        /// </summary>
        public void SetOpacity(BaseLayerInfo layer)
        {
            if (layer == null)
            {
                return;
            }
            baseLayerService.SetOpacity(layer, layer.Opacity);
        }

        /// <summary>
        /// 清空错误文案（打开高级设置浮出层时调用）。
        /// </summary>
        public void ClearErrorMessage()
        {
            ClearError();
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        private void EnsureLoaded()
        {
            if (loaded)
            {
                return;
            }
            loaded = true;
            ReloadBaseLayers();
        }

        /// <summary>
        /// 按 <see cref="SimpleMode"/> 从配置重建集合。与迁移前一致：重建会丢掉原来的选中项。
        /// </summary>
        private void ReloadBaseLayers()
        {
            IEnumerable<BaseLayerInfo> source = Settings?.BaseLayers ?? Enumerable.Empty<BaseLayerInfo>();
            if (simpleMode)
            {
                source = source.Where(p => p.Enable);
            }
            BaseLayers = new ObservableCollection<BaseLayerInfo>(source);
            SelectedItem = null;
        }
    }
}
