using CommunityToolkit.Mvvm.ComponentModel;
using FzLib.Programming;
using Newtonsoft.Json;
using Newtonsoft.Json.Linq;
using System;
using System.Collections;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Linq;

namespace MapBoard.Model
{
    /// <summary>
    /// 图层集合
    /// </summary>
    /// <remarks>
    /// B6 起去掉 PropertyChanged.Fody：属性通知走 <see cref="ObservableObject.SetProperty{T}"/>，
    /// 集合变更通知与图层属性冒泡保持原来的实现。
    /// </remarks>
    public class LayerCollection : ObservableObject, IReadOnlyList<ILayerInfo>, INotifyCollectionChanged
    {
        private string mapViewExtentJson;
        private int selectedIndex;

        /// <summary>
        /// 已经挂上 <see cref="Layer_PropertyChanged"/> 的图层。
        /// 集合被 Clear（只报 Reset、不带 OldItems）时靠它把旧图层的订阅摘掉。
        /// </summary>
        private readonly List<LayerInfo> subscribedLayers = new List<LayerInfo>();

        public LayerCollection()
        {
        }

        /// <summary>
        /// 图层集合改变事件，将和LayerList的同步
        /// </summary>
        public event NotifyCollectionChangedEventHandler CollectionChanged;

        public event EventHandler<LayerPropertyChangedEventArgs> LayerPropertyChanged;

        /// <summary>
        /// 图层数量
        /// </summary>
        public int Count => LayerList?.Count ?? 0;

        /// <summary>
        /// 地图边界位置
        /// </summary>
        public string MapViewExtentJson
        {
            get => mapViewExtentJson;
            set => SetProperty(ref mapViewExtentJson, value);
        }

        /// <summary>
        /// 当前选择的图层序号
        /// </summary>
        public int SelectedIndex
        {
            get => selectedIndex;
            set => SetProperty(ref selectedIndex, value);
        }

        /// <summary>
        /// 实际的图层列表
        /// </summary>
        protected ObservableCollection<ILayerInfo> LayerList { get; private set; }

        public ILayerInfo this[int index] => LayerList[index];

        /// <summary>
        /// 从序列化后的JSON文件加载图层
        /// </summary>
        /// <param name="path">layers.json 路径</param>
        /// <exception cref="InvalidDataException">文件不可读，或内容不是合法的图层配置</exception>
        public static LayerCollection FromFile(string path)
        {
            if (string.IsNullOrEmpty(path))
            {
                throw new ArgumentException("图层配置路径不能为空", nameof(path));
            }

            string content;
            try
            {
                content = File.ReadAllText(path);
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                throw new InvalidDataException($"无法读取图层配置文件“{path}”：{ex.Message}", ex);
            }

            JObject json;
            try
            {
                json = JObject.Parse(content);
            }
            catch (JsonException ex)
            {
                throw new InvalidDataException($"图层配置文件“{path}”不是合法的 JSON：{ex.Message}", ex);
            }

            var instance = new LayerCollection();
            instance.MapViewExtentJson = ReadOptionalString(json[nameof(MapViewExtentJson)], path);
            instance.SelectedIndex = ReadOptionalInt(json[nameof(SelectedIndex)], path);

            var layersJson = json["Layers"];
            if (layersJson != null && layersJson.Type != JTokenType.Array)
            {
                throw new InvalidDataException($"图层配置文件“{path}”的 Layers 字段不是数组（实际为 {layersJson.Type}）");
            }

            instance.SetLayers(new ObservableCollection<ILayerInfo>());
            if (layersJson is JArray layerJsonArray)
            {
                foreach (JToken token in layerJsonArray)
                {
                    if (token is not JObject jLayer)
                    {
                        // 数组里混入 null/标量时忽略该条，不当作整份配置损坏
                        continue;
                    }
                    LayerInfo layer;
                    try
                    {
                        layer = jLayer.ToObject<LayerInfo>();
                    }
                    catch (Exception ex) when (ex is JsonException or InvalidCastException or InvalidOperationException
                        or FormatException or OverflowException or ArgumentException)
                    {
                        throw new InvalidDataException($"图层配置文件“{path}”中存在无法解析的图层：{ex.Message}", ex);
                    }
                    //用于迁移旧版的Symbols到新版的Renderer
                    VersionTransition.V20220222_SymbolsToRenderer(jLayer, layer);
                    instance.LayerList.Add(layer);
                }
            }
            return instance;
        }

        /// <summary>
        /// 读取可选的字符串字段。类型不合法时按“缺失”处理：
        /// 它只是可重新生成的视图状态，不能据此判定整个工程配置损坏（否则会把好工程隔离掉）。
        /// Model 层不依赖日志设施，因此这里不写日志。
        /// </summary>
        private static string ReadOptionalString(JToken token, string path)
        {
            if (token == null || token.Type == JTokenType.Null)
            {
                return null;
            }
            if (token is JValue value && value.Type == JTokenType.String)
            {
                return (string)value;
            }
            return null;
        }

        /// <summary>
        /// 读取可选的整数字段。类型不合法时抛 <see cref="InvalidDataException"/>：
        /// 选中索引已损坏说明整份配置结构不可信，应走 D23 的隔离 + 提示路径。
        /// </summary>
        private static int ReadOptionalInt(JToken token, string path)
        {
            if (token == null || token.Type == JTokenType.Null)
            {
                return 0;
            }
            if (token is JValue value && value.Type == JTokenType.Integer)
            {
                try
                {
                    return Convert.ToInt32(value.Value);
                }
                catch (OverflowException ex)
                {
                    throw new InvalidDataException($"图层配置文件“{path}”的 {nameof(SelectedIndex)} 字段数值超出范围", ex);
                }
            }
            throw new InvalidDataException(
                $"图层配置文件“{path}”的 {nameof(SelectedIndex)} 字段类型不正确（实际为 {token.Type}，应为整数）");
        }

        /// <summary>
        /// 是否包含某图层
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        public bool Contains(ILayerInfo layer)
        {
            return LayerList.Contains(layer);
        }

        /// <summary>
        /// 获取迭代器
        /// </summary>
        /// <returns></returns>
        public IEnumerator<ILayerInfo> GetEnumerator()
        {
            return LayerList?.GetEnumerator();
        }

        /// <summary>
        /// 获取迭代器
        /// </summary>
        /// <returns></returns>
        IEnumerator IEnumerable.GetEnumerator()
        {
            return LayerList?.GetEnumerator();
        }

        public int IndexOf(ILayerInfo layer)
        {
            return LayerList?.IndexOf(layer) ?? -1;
        }

        /// <summary>
        /// 序列化为JSON
        /// </summary>
        /// <param name="path"></param>
        public void Save(string path)
        {
            JObject json = new JObject
            {
                { nameof(MapViewExtentJson), MapViewExtentJson },
                { nameof(SelectedIndex), SelectedIndex },
                { "Layers", JArray.FromObject(GetLayersForSave()) }
            };
            string jsonStr = json.ToString(Formatting.Indented);
            string dir = Path.GetDirectoryName(path);
            if (!Directory.Exists(dir))
            {
                Directory.CreateDirectory(dir);
            }
            // 先写临时文件再替换，避免写到一半崩溃把整个图层配置写坏
            string tempPath = path + ".tmp";
            File.WriteAllText(tempPath, jsonStr);
            if (File.Exists(path))
            {
                File.Replace(tempPath, path, null);
            }
            else
            {
                File.Move(tempPath, path);
            }
        }

        /// <summary>
        /// 写盘时要序列化的图层集合。
        /// </summary>
        /// <remarks>
        /// 默认就是当前列表；子类可以在此基础上补上“本次没加载出来、但配置必须保留”的图层（见 D17）。
        /// </remarks>
        protected virtual IEnumerable<ILayerInfo> GetLayersForSave()
        {
            return LayerList ?? Enumerable.Empty<ILayerInfo>();
        }

        /// <summary>
        /// 设置数据源
        /// </summary>
        /// <param name="layers"></param>
        protected void SetLayers(ObservableCollection<ILayerInfo> layers)
        {
            Debug.Assert(layers != null);
            if (LayerList != null)
            {
                LayerList.CollectionChanged -= LayerList_CollectionChanged;
                // 旧列表里的图层还挂着自己的属性变更处理器，不摘掉就会一直触达本集合（B7 修的 D34）
                foreach (LayerInfo oldLayer in LayerList.OfType<LayerInfo>())
                {
                    oldLayer.PropertyChanged -= Layer_PropertyChanged;
                    subscribedLayers.Remove(oldLayer);
                }
            }
            LayerList = layers;

            LayerList.CollectionChanged += LayerList_CollectionChanged;
            // 传入非空列表时也要把订阅补上，否则这批图层的属性变更不会冒泡（目前唯一的调用点都传空表，
            // 但那是调用点的巧合，不该靠它维持正确性）
            foreach (LayerInfo layer in layers.OfType<LayerInfo>())
            {
                if (!subscribedLayers.Contains(layer))
                {
                    layer.PropertyChanged += Layer_PropertyChanged;
                    subscribedLayers.Add(layer);
                }
            }
        }

        /// <summary>
        /// 任意图层中某个属性发生改变
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void Layer_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            LayerPropertyChanged?.Invoke(this, new LayerPropertyChangedEventArgs(sender as LayerInfo, e.PropertyName));
        }


        private void LayerList_CollectionChanged(object sender, NotifyCollectionChangedEventArgs e)
        {
            IEnumerable<LayerInfo> newLayers = null;
            IEnumerable<LayerInfo> oldLayers = null;
            switch (e.Action)
            {
                case NotifyCollectionChangedAction.Add:
                    newLayers = e.NewItems.Cast<LayerInfo>();
                    break;

                case NotifyCollectionChangedAction.Remove:
                    oldLayers = e.OldItems.Cast<LayerInfo>();
                    break;

                case NotifyCollectionChangedAction.Replace:
                    oldLayers = e.OldItems.Cast<LayerInfo>();
                    newLayers = e.NewItems.Cast<LayerInfo>();
                    break;

                case NotifyCollectionChangedAction.Reset:
                    // Clear() 只报 Reset、不带 OldItems，靠订阅清单把旧图层摘干净，
                    // 否则清空之后这些图层仍然把属性变更转发给本集合（B7 修的 D34）
                    oldLayers = subscribedLayers.ToArray();
                    break;
            }
            if (newLayers != null)
            {
                foreach (LayerInfo layer in newLayers)
                {
                    if (!subscribedLayers.Contains(layer))
                    {
                        layer.PropertyChanged += Layer_PropertyChanged;
                        subscribedLayers.Add(layer);
                    }
                }
            }
            if (oldLayers != null)
            {
                foreach (LayerInfo layer in oldLayers)
                {
                    layer.PropertyChanged -= Layer_PropertyChanged;
                    subscribedLayers.Remove(layer);
                }
            }
            CollectionChanged?.Invoke(sender, e);
        }

        public class LayerPropertyChangedEventArgs : PropertyChangedEventArgs
        {
            public LayerPropertyChangedEventArgs(ILayerInfo layer, string propertyName) : base(propertyName)
            {
                Layer = layer;
            }

            public ILayerInfo Layer { get; set; }
        }
    }
}


