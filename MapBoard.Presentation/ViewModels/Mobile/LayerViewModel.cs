using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.Util;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Mobile
{
    /// <summary>
    /// 图层面板：图层集合、分组视图与空状态。
    /// </summary>
    /// <remarks>
    /// 迁移前这个类里直接读 <c>MobileConfig.Instance</c> 并拼提示文案；现在设置与对话框都走注入的共享契约。
    /// 分组规则仍在共享的 <see cref="LayerGrouping"/>，这里只负责把结果包成 CollectionView 原生分组
    /// 需要的“项集合”（<see cref="LayerGroupList"/>），以及维护按层序/按分组两种显示状态。
    /// </remarks>
    public sealed class LayerViewModel : MobileViewModelBase
    {
        private readonly IDialogService dialogs;

        private readonly IMobileShell shell;

        private MapLayerCollection layers;

        private bool isEmpty = true;

        public LayerViewModel(IMobileSettingsService settings, IDialogService dialogs, IMobileShell shell)
        {
            this.dialogs = dialogs ?? throw new ArgumentNullException(nameof(dialogs));
            this.shell = shell ?? throw new ArgumentNullException(nameof(shell));
            Settings = settings;
        }

        /// <summary>
        /// 按分组视图的数据源：每个元素既是一个组，也是组内图层的集合。
        /// </summary>
        public ObservableCollection<LayerGroupList> Groups { get; } = new();

        /// <summary>
        /// 图层集合。按层序视图直接绑定它，分组视图在赋值时重建。
        /// </summary>
        public MapLayerCollection Layers
        {
            get => layers;
            set
            {
                if (SetProperty(ref layers, value))
                {
                    Update();
                }
            }
        }

        /// <summary>
        /// 图层数为 0（含地图尚未加载）。面板据此显示空状态提示。
        /// </summary>
        public bool IsEmpty
        {
            get => isEmpty;
            private set => SetProperty(ref isEmpty, value);
        }

        /// <summary>
        /// 按分组显示（true）还是按层序显示（false）。写入设置，由应用退出时统一落盘（与迁移前一致）。
        /// </summary>
        public bool GroupLayers
        {
            get => Settings?.GroupLayers ?? false;
            set
            {
                if (Settings == null || Settings.GroupLayers == value)
                {
                    return;
                }

                Settings.GroupLayers = value;
                OnPropertyChanged();
            }
        }

        /// <summary>
        /// 单条图层的菜单项，顺序与 <see cref="LayerMenuTitle"/> 一起交给平台菜单显示；
        /// 视图按下标把选择转回具体动作。
        /// </summary>
        public IReadOnlyList<string> LayerMenuItems { get; } = new[] { "查询要素", "属性表", "配置样式", "删除" };

        /// <summary>
        /// 图层菜单的标题。非空时平台改用带标题的列表对话框。
        /// </summary>
        public string LayerMenuTitle => "图层选项";

        /// <summary>
        /// 重新生成分组并刷新空状态。
        /// </summary>
        public void Update()
        {
            // 旧分组还挂着组内图层的属性变更事件，重建前必须退订，否则每刷一次就多挂一遍
            foreach (LayerGroupList group in Groups)
            {
                group.Detach();
            }

            Groups.Clear();

            try
            {
                IMapLayerInfo[] allLayers = Layers is null
                    ? Array.Empty<IMapLayerInfo>()
                    : Layers.OfType<IMapLayerInfo>().ToArray();
                foreach (LayerGroup<IMapLayerInfo> group in LayerGrouping.Build(allLayers))
                {
                    Groups.Add(new LayerGroupList(group));
                }

                IsEmpty = Layers is null || Layers.Count == 0;
            }
            catch (Exception ex)
            {
                // 旧实现是空 catch，分组出错时面板只会静默变空白（D9），至少留一条调试日志
                Debug.WriteLine($"更新图层分组失败：{ex}");
                IsEmpty = true;
            }
        }

        /// <summary>
        /// 确认后删除一个图层并保存图层配置。删除本身是 Core 的图层集合操作（不涉及界面类型）。
        /// </summary>
        public async Task RemoveLayerAsync(IMapLayerInfo layer)
        {
            if (layer == null || Layers == null)
            {
                return;
            }

            if (!await dialogs.ShowYesNoAsync("移除图层", "是否移除选择的图层？"))
            {
                return;
            }

            try
            {
                await Layers.RemoveAsync(layer);
                Layers.Save();
            }
            catch (Exception ex)
            {
                await dialogs.ShowErrorAsync(ex, "移除图层失败");
            }
        }

        /// <summary>
        /// 关闭全部非独立面板。视图打开图层相关对话框前先收掉侧栏。
        /// </summary>
        public void CloseAllPanels()
        {
            shell.CloseAllPanels();
        }
    }

    /// <summary>
    /// 一个分组的项集合。
    /// </summary>
    /// <remarks>
    /// CollectionView 的分组要求组的元素本身是“项的集合”，所以这里继承 <see cref="List{T}"/>，
    /// 同时把组名、默认组标记与三态可见性挂在集合对象上供组头模板绑定。
    /// 组头要随组内图层的可见性实时变化，因此监听组内图层的属性变更（重建前用 <see cref="Detach"/> 退订）。
    /// </remarks>
    public sealed class LayerGroupList : List<IMapLayerInfo>, INotifyPropertyChanged
    {
        private bool? visible;

        public LayerGroupList(LayerGroup<IMapLayerInfo> group) : base(group.Layers)
        {
            Name = group.Name;
            IsDefault = group.IsDefault;
            visible = group.Visible;
            foreach (IMapLayerInfo layer in this)
            {
                layer.PropertyChanged += Layer_PropertyChanged;
            }
        }

        public event PropertyChangedEventHandler PropertyChanged;

        /// <summary>
        /// 组名。未分组图层所在的组用“（无）”。
        /// </summary>
        public string Name { get; }

        /// <summary>
        /// 是否是未分组图层所在的默认组。
        /// </summary>
        public bool IsDefault { get; }

        /// <summary>
        /// 组内可见性：true 全可见、false 全不可见、null 部分可见。
        /// </summary>
        public bool? Visible
        {
            get => visible;
            private set
            {
                if (visible == value)
                {
                    return;
                }

                visible = value;
                OnPropertyChanged(nameof(Visible));
                OnPropertyChanged(nameof(VisibleText));
            }
        }

        /// <summary>
        /// 组头右侧的三态文字。Switch 表达不了第三态，这里用“全部可见 / 全部隐藏 / 部分可见”表示。
        /// </summary>
        public string VisibleText => Visible switch
        {
            true => "全部可见",
            false => "全部隐藏",
            _ => "部分可见",
        };

        /// <summary>
        /// 把整组图层设为同一可见性。
        /// </summary>
        public void SetAllVisible(bool value)
        {
            foreach (IMapLayerInfo layer in this)
            {
                layer.LayerVisible = value;
            }

            RefreshVisible();
        }

        /// <summary>
        /// 退订组内图层的属性变更事件。分组被重建前必须调用，否则旧分组会被图层的事件表钉住。
        /// </summary>
        public void Detach()
        {
            foreach (IMapLayerInfo layer in this)
            {
                layer.PropertyChanged -= Layer_PropertyChanged;
            }
        }

        private void Layer_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (string.IsNullOrEmpty(e.PropertyName) || e.PropertyName == nameof(ILayerInfo.LayerVisible))
            {
                RefreshVisible();
            }
        }

        private void RefreshVisible()
        {
            Visible = LayerGrouping.GetVisible(this, p => p.LayerVisible);
        }

        private void OnPropertyChanged(string propertyName)
        {
            PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propertyName));
        }
    }
}
