using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using System;
using System.Collections;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.ComponentModel;
using System.Linq;

namespace MapBoard.Presentation.ViewModels.Panels
{
    /// <summary>
    /// 图层列表面板需要的图层集合视图。
    /// </summary>
    /// <remarks>
    /// <para>
    /// 之所以不直接依赖 <see cref="MapLayerCollection"/>：加载失败的占位记录（D63）只能由真实的加载链路
    /// 往集合里塞，单测里没有可用的移动地理数据库，也就没有公开办法造出“既有真实图层、又有占位项”的状态。
    /// 把面板需要的那一小块读能力抽出来之后，单测用一个纯内存的假实现就能覆盖占位项的插入、删除与选中规则；
    /// 桌面端由 <see cref="MapLayerCollectionSource"/> 适配真实集合适配。
    /// </para>
    /// <para>
    /// 生命周期由 ViewModel 拥有：<see cref="IDisposable.Dispose"/> 时 ViewModel 会连同它一起退订。
    /// </para>
    /// </remarks>
    public interface ILayerListSource : INotifyPropertyChanged, IDisposable
    {
        /// <summary>
        /// 真实图层（顺序即图层压盖顺序）。
        /// </summary>
        IReadOnlyList<ILayerInfo> Layers { get; }

        /// <summary>
        /// 当前选中的图层；只可能是真实图层。
        /// </summary>
        IMapLayerInfo Selected { get; set; }

        /// <summary>
        /// 本次启动加载失败的图层配置。它带着变更通知，删除一条后界面要立刻刷新。
        /// </summary>
        ReadOnlyObservableCollection<UnloadedLayerEntry> UnloadedLayers { get; }

        /// <summary>
        /// 真实图层集合发生了增删或移动。
        /// </summary>
        event NotifyCollectionChangedEventHandler LayersChanged;

        /// <summary>
        /// 某个真实图层的属性变了（分组、可见性等）。
        /// </summary>
        event EventHandler<LayerCollection.LayerPropertyChangedEventArgs> LayerPropertyChanged;

        /// <summary>
        /// 从配置里移除一条加载失败的图层记录（不删数据库表）。
        /// </summary>
        void RemoveUnloaded(UnloadedLayerEntry entry);
    }

    /// <summary>
    /// 把 <see cref="MapLayerCollection"/> 适配成面板需要的 <see cref="ILayerListSource"/>。
    /// </summary>
    public sealed class MapLayerCollectionSource : ILayerListSource
    {
        private readonly MapLayerCollection layers;
        private bool isDisposed;

        public MapLayerCollectionSource(MapLayerCollection layers)
        {
            this.layers = layers ?? throw new ArgumentNullException(nameof(layers));
            layers.CollectionChanged += Layers_CollectionChanged;
            layers.LayerPropertyChanged += Layers_LayerPropertyChanged;
            layers.PropertyChanged += Layers_PropertyChanged;
        }

        /// <inheritdoc />
        public IReadOnlyList<ILayerInfo> Layers => layers;

        /// <inheritdoc />
        public IMapLayerInfo Selected
        {
            get => layers.Selected;
            set => layers.Selected = value;
        }

        /// <inheritdoc />
        public ReadOnlyObservableCollection<UnloadedLayerEntry> UnloadedLayers => layers.UnloadedLayers;

        /// <inheritdoc />
        public event NotifyCollectionChangedEventHandler LayersChanged;

        /// <inheritdoc />
        public event EventHandler<LayerCollection.LayerPropertyChangedEventArgs> LayerPropertyChanged;

        /// <inheritdoc />
        public event PropertyChangedEventHandler PropertyChanged;

        /// <inheritdoc />
        public void RemoveUnloaded(UnloadedLayerEntry entry)
        {
            layers.RemoveUnloaded(entry);
        }

        /// <inheritdoc />
        public void Dispose()
        {
            if (isDisposed)
            {
                return;
            }
            isDisposed = true;
            layers.CollectionChanged -= Layers_CollectionChanged;
            layers.LayerPropertyChanged -= Layers_LayerPropertyChanged;
            layers.PropertyChanged -= Layers_PropertyChanged;
        }

        private void Layers_CollectionChanged(object sender, NotifyCollectionChangedEventArgs e)
        {
            LayersChanged?.Invoke(this, e);
        }

        private void Layers_LayerPropertyChanged(object sender, LayerCollection.LayerPropertyChangedEventArgs e)
        {
            LayerPropertyChanged?.Invoke(this, e);
        }

        private void Layers_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            PropertyChanged?.Invoke(this, e);
        }
    }

    /// <summary>
    /// 图层列表面板的状态：合成列表（真实图层 + 加载失败的占位项）、选中同步、分组与分组可见性。
    /// </summary>
    /// <remarks>
    /// <para>
    /// 视图只留控件层面的东西（模板切换、分组视图、Flyout、拖放、滚动）。这里不碰任何 WPF 类型。
    /// </para>
    /// <para>
    /// L2：只订阅注入的 <see cref="ViewModelBase.Settings"/>，不再订阅进程级的静态配置；<see cref="Dispose"/>
    /// 里连同图层集合的事件一起退订，面板卸载后不会再被设置或图层集合钉住。
    /// </para>
    /// </remarks>
    public sealed class LayerListPanelViewModel : ViewModelBase, IDisposable
    {
        private readonly ILayerListSource layers;
        private readonly ILoggerAdapter logger;

        private IMapLayerInfo selectedItem;
        private int viewType;
        private bool isChangingGroupVisible;
        private bool isRebuildingItems;
        private bool isDisposed;

        /// <summary>
        /// 用真实的图层集合适配一个数据源。
        /// </summary>
        public LayerListPanelViewModel(MapLayerCollection layers, ISettingsService settings, ILoggerAdapter logger)
            : this(new MapLayerCollectionSource(layers), settings, logger)
        {
        }

        /// <summary>
        /// 用任意 <see cref="ILayerListSource"/> 构造（单测用假实现）。
        /// </summary>
        public LayerListPanelViewModel(ILayerListSource layers, ISettingsService settings, ILoggerAdapter logger)
        {
            this.layers = layers ?? throw new ArgumentNullException(nameof(layers));
            this.logger = logger;
            Settings = settings;

            Items = new ObservableCollection<object>();
            Groups = new ObservableCollection<GroupInfo>();

            // 记忆的分组方式只在 0~2 之间才可信，越界时回落到“顺序”，与原来的 Initialize 一致
            int savedViewType = settings?.LastLayerListGroupType ?? 0;
            viewType = savedViewType is >= 0 and < 3 ? savedViewType : 0;

            selectedItem = layers.Selected;

            layers.LayersChanged += Layers_LayersChanged;
            layers.LayerPropertyChanged += Layers_LayerPropertyChanged;
            layers.PropertyChanged += Layers_PropertyChanged;
            ((INotifyCollectionChanged)layers.UnloadedLayers).CollectionChanged += UnloadedLayers_CollectionChanged;
            if (Settings != null)
            {
                Settings.PropertyChanged += Settings_PropertyChanged;
            }

            RebuildItems(forceNotification: false);
            GenerateGroups();
        }

        /// <summary>
        /// 列表实际显示的内容：真实图层与加载失败占位项的合成。
        /// </summary>
        public ObservableCollection<object> Items { get; }

        /// <summary>
        /// 分组信息（只由真实图层生成，占位项不参与分组）。
        /// </summary>
        public ObservableCollection<GroupInfo> Groups { get; }

        /// <summary>
        /// 图层列表的分组方式：0 顺序 / 1 组别 / 2 类型。
        /// </summary>
        public int ViewType
        {
            get => viewType;
            set
            {
                // 越界的值不写入，避免持久化一个视图层无法处理的分组方式
                if (value is < 0 or > 2)
                {
                    return;
                }
                if (SetProperty(ref viewType, value) && Settings != null)
                {
                    Settings.LastLayerListGroupType = value;
                }
            }
        }

        /// <summary>
        /// 图层列表是否使用简约模式。设置本体在 <see cref="ViewModelBase.Settings"/> 上，
        /// 这里只做只读转发，供视图据此切换数据模板。
        /// </summary>
        public bool UseCompactLayerList => Settings?.UseCompactLayerList ?? false;

        /// <summary>
        /// 当前选中的真实图层；占位项永远不可能成为选中项。
        /// </summary>
        /// <remarks>
        /// 属性类型刻意是 <see cref="object"/>：如果声明成 <see cref="IMapLayerInfo"/>，WPF 绑定在把
        /// <see cref="UnloadedLayerEntry"/> 塞进来时会先做类型转换、于 setter 之前就失败；声明成 object
        /// 才能真的“收到占位项再恢复原值”。对外的语义仍是“要么是真实图层，要么是 null”。
        /// </remarks>
        public object SelectedItem
        {
            get => selectedItem;
            set
            {
                if (value == null)
                {
                    SetSelectedLayer(null);
                    return;
                }
                if (value is not IMapLayerInfo layer)
                {
                    // 占位项（或任何非图层对象）不允许被选中：保持原值。
                    // 这里不发 PropertyChanged：占位行需要保留高亮，
                    // 右键菜单才能识别出“正在操作一条加载失败的占位记录”。
                    // 列表顶部的图层名改绑 dataGrid.SelectedItem，选中占位行时会显示它自己的名字。
                    return;
                }
                SetSelectedLayer(layer);
            }
        }

        /// <summary>
        /// 视图把 <c>SelectedItems</c> 转交进来。只有恰好选中一个真实图层时才改变当前图层，
        /// 与原有语义一致（多选或占位项都视为“没有当前图层”）。
        /// </summary>
        /// <param name="selectedItems">列表的选中项集合；允许为 null。</param>
        public void SetSelection(IList selectedItems)
        {
            if (isRebuildingItems || isDisposed)
            {
                return;
            }
            if (selectedItems != null && selectedItems.Count == 1)
            {
                SelectedItem = selectedItems[0];
            }
            else
            {
                SelectedItem = null;
            }
        }

        /// <summary>
        /// 删除一条加载失败的占位记录。调用方（视图）负责随后保存图层配置。
        /// </summary>
        public void RemoveUnloaded(UnloadedLayerEntry entry)
        {
            if (entry == null)
            {
                throw new ArgumentNullException(nameof(entry));
            }
            logger?.Info($"移除加载失败的图层占位：{entry.Name ?? entry.Layer?.SourceName}");
            layers.RemoveUnloaded(entry);
        }

        /// <summary>
        /// 由真实图层重新生成分组。
        /// </summary>
        public void GenerateGroups()
        {
            Groups.Clear();
            IReadOnlyList<ILayerInfo> realLayers = layers.Layers;
            if (realLayers.Any(p => string.IsNullOrEmpty(p.Group)))
            {
                Groups.Add(new GroupInfo(
                    "（无）",
                    GetGroupVisible(realLayers.Where(p => string.IsNullOrEmpty(p.Group))),
                    true));
            }
            foreach (IGrouping<string, ILayerInfo> group in realLayers
                .Where(p => !string.IsNullOrEmpty(p.Group))
                .GroupBy(p => p.Group))
            {
                Groups.Add(new GroupInfo(group.Key, GetGroupVisible(group)));
            }
        }

        /// <summary>
        /// 单击分组多选框：把该组所有真实图层的可见性写成同一个值。
        /// </summary>
        public void SetGroupVisible(GroupInfo group)
        {
            if (group == null)
            {
                throw new ArgumentNullException(nameof(group));
            }
            isChangingGroupVisible = true;
            try
            {
                foreach (ILayerInfo layer in GetLayersByGroup(group).ToList())
                {
                    layer.LayerVisible = group.Visible ?? false;
                }
            }
            finally
            {
                isChangingGroupVisible = false;
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        /// <inheritdoc />
        public void Dispose()
        {
            if (isDisposed)
            {
                return;
            }
            isDisposed = true;
            if (Settings != null)
            {
                Settings.PropertyChanged -= Settings_PropertyChanged;
            }
            layers.LayersChanged -= Layers_LayersChanged;
            layers.LayerPropertyChanged -= Layers_LayerPropertyChanged;
            layers.PropertyChanged -= Layers_PropertyChanged;
            ((INotifyCollectionChanged)layers.UnloadedLayers).CollectionChanged -= UnloadedLayers_CollectionChanged;
            layers.Dispose();
        }

        private bool? GetGroupVisible(IEnumerable<ILayerInfo> groupLayers)
        {
            int count = 0;
            int visibleCount = 0;
            foreach (ILayerInfo layer in groupLayers)
            {
                count++;
                if (layer.LayerVisible)
                {
                    visibleCount++;
                }
            }
            if (visibleCount == 0)
            {
                return false;
            }
            return count == visibleCount ? true : null;
        }

        private IEnumerable<ILayerInfo> GetLayersByGroup(GroupInfo group)
        {
            return group.IsNull
                ? layers.Layers.Where(p => string.IsNullOrEmpty(p.Group))
                : layers.Layers.Where(p => p.Group == group.Name);
        }

        private void SetSelectedLayer(IMapLayerInfo layer)
        {
            if (ReferenceEquals(selectedItem, layer))
            {
                return;
            }
            selectedItem = layer;
            if (!ReferenceEquals(layers.Selected, layer))
            {
                layers.Selected = layer;
            }
            OnPropertyChanged(nameof(SelectedItem));
        }

        private void Layers_LayersChanged(object sender, NotifyCollectionChangedEventArgs e)
        {
            RebuildItems();
            GenerateGroups();
        }

        private void UnloadedLayers_CollectionChanged(object sender, NotifyCollectionChangedEventArgs e)
        {
            RebuildItems();
        }

        private void Layers_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName != nameof(ILayerListSource.Selected))
            {
                return;
            }
            if (ReferenceEquals(selectedItem, layers.Selected))
            {
                return;
            }
            selectedItem = layers.Selected;
            OnPropertyChanged(nameof(SelectedItem));
        }

        private void Layers_LayerPropertyChanged(object sender, LayerCollection.LayerPropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(ILayerInfo.Group))
            {
                GenerateGroups();
            }
            else if (e.PropertyName == nameof(ILayerInfo.LayerVisible) && !isChangingGroupVisible)
            {
                foreach (GroupInfo group in Groups)
                {
                    group.Visible = GetGroupVisible(GetLayersByGroup(group));
                }
            }
        }

        private void Settings_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(ISettingsService.UseCompactLayerList))
            {
                OnPropertyChanged(nameof(UseCompactLayerList));
            }
        }

        /// <summary>
        /// 按「真实图层顺序 + 失败图层按原索引插回」重建合成列表。
        /// </summary>
        /// <remarks>
        /// 占位项按 <see cref="UnloadedLayerEntry.Index"/> 升序插入，与写盘时
        /// <c>MapLayerCollection.GetLayersForSave</c> 的插回口径一致：索引超出末尾时追加到最后。
        /// 这样一次偶发加载失败不会让列表里的位置和重新打开后的顺序对不上。
        /// </remarks>
        private void RebuildItems(bool forceNotification = true)
        {
            if (isDisposed)
            {
                return;
            }
            List<object> desired = BuildItems();
            if (Items.SequenceEqual(desired))
            {
                if (forceNotification)
                {
                    OnPropertyChanged(nameof(SelectedItem));
                }
                return;
            }

            isRebuildingItems = true;
            try
            {
                Items.Clear();
                foreach (object item in desired)
                {
                    Items.Add(item);
                }
            }
            finally
            {
                isRebuildingItems = false;
            }

            // 选中的图层被删掉时，集合里的 Selected 也要跟着清掉；否则当前图层会停在一个已经不在列表里的对象上
            if (selectedItem != null && !desired.Contains(selectedItem))
            {
                selectedItem = null;
                if (layers.Selected != null)
                {
                    layers.Selected = null;
                }
            }
            // 合成列表换了对象，视图的选中项需要重新对齐一次
            OnPropertyChanged(nameof(SelectedItem));
        }

        private List<object> BuildItems()
        {
            List<object> result = layers.Layers.OfType<IMapLayerInfo>().Cast<object>().ToList();
            foreach (UnloadedLayerEntry entry in layers.UnloadedLayers.OrderBy(p => p.Index))
            {
                int index = Math.Clamp(entry.Index, 0, result.Count);
                result.Insert(index, entry);
            }
            return result;
        }
    }
}
