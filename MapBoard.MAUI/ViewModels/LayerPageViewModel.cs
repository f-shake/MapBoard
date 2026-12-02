using FzLib.Programming;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Util;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Diagnostics;

namespace MapBoard.ViewModels
{
    /// <summary>
    /// 图层面板的分组与空状态。
    /// </summary>
    /// <remarks>
    /// B10.1 把分组规则搬到共享层 <see cref="LayerGrouping"/>：这里不再自己算默认组与三态可见性，
    /// 只负责把它的结果包成 CollectionView 原生分组所需的“项集合”（<see cref="LayerGroupList"/>）。
    /// </remarks>
    public class LayerViewViewModel : INotifyPropertyChanged
    {
        private MapLayerCollection layers;
        private bool isEmpty = true;

        public event PropertyChangedEventHandler PropertyChanged;

        /// <summary>
        /// 按分组视图的数据源：每个元素既是一个组，也是组内图层的集合。
        /// </summary>
        public ObservableCollection<LayerGroupList> Groups { get; } = new ObservableCollection<LayerGroupList>();

        /// <summary>
        /// 图层集合。按层序视图直接绑定它，分组视图由 <see cref="Update"/> 从中构建。
        /// </summary>
        public MapLayerCollection Layers
        {
            get => layers;
            set => this.SetValueAndNotify(ref layers, value, nameof(Layers));
        }

        /// <summary>
        /// 图层数为 0（含地图尚未加载）。面板据此显示空状态提示。
        /// </summary>
        public bool IsEmpty
        {
            get => isEmpty;
            private set => this.SetValueAndNotify(ref isEmpty, value, nameof(IsEmpty));
        }

        public string[] ViewTypes { get; } = { "按层序", "按分组" };

        /// <summary>
        /// 重新生成分组并刷新空状态。
        /// </summary>
        public void Update()
        {
            // 旧分组还挂着组内图层的属性变更事件，重建前必须退订，否则每刷一次就多挂一遍
            foreach (var group in Groups)
            {
                group.Detach();
            }
            Groups.Clear();

            try
            {
                var allLayers = Layers is null
                    ? Array.Empty<IMapLayerInfo>()
                    : Layers.OfType<IMapLayerInfo>().ToArray();
                foreach (var group in LayerGrouping.Build(allLayers))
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
            foreach (var layer in this)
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
            foreach (var layer in this)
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
            foreach (var layer in this)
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
