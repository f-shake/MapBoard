using CommunityToolkit.Mvvm.ComponentModel;
using Esri.ArcGISRuntime.Mapping;
using Esri.ArcGISRuntime.Symbology;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Drawing;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Panels
{
    /// <summary>
    /// 图层设置面板的状态与逻辑：图层名、标注、唯一值符号系统（Key）以及配置与界面的双向转换。
    /// </summary>
    /// <remarks>
    /// <para>
    /// 只由控件完成的部分留在视图：手风琴展开、字段菜单与表达式光标插入、符号“应用到所有类型”的视觉树反查。
    /// 地图当前比例尺也由视图作为方法参数传进来（<see cref="IMapInteractionService"/> 没有暴露 MapScale，
    /// 不为这一个用途扩门面签名）。
    /// </para>
    /// <para>
    /// 通知全部显式发出：原来的 <c>[AlsoNotifyFor]</c>（KeyFields → KeyFieldsComboBoxText、
    /// SelectedKey → IsChangeOrDeleteKeyButtonEnabled）与手写 <c>Notify</c> 改成
    /// <see cref="ObservableObject.SetProperty"/> + <see cref="ObservableObject.OnPropertyChanged(string)"/>。
    /// </para>
    /// </remarks>
    public class LayerSettingPanelViewModel : ViewModelBase
    {
        /// <summary>
        /// 默认分类的显示名。
        /// </summary>
        private const string DefaultKeyName = "（默认）";

        private readonly IDialogService dialog;

        private readonly ILoggerAdapter logger;

        private readonly Random random = new Random();

        private bool isClassesButtonEnabled;

        private List<SelectableField> keyFields;

        private LabelInfo label;

        private ObservableCollection<LabelInfo> labels = new ObservableCollection<LabelInfo>();

        private string layerName = "图层名称";

        private string rendererRawJson;

        private bool rendererUseRawJson;

        private KeySymbolPair selectedKey;

        /// <summary>
        /// 创建图层设置面板的 ViewModel。
        /// </summary>
        /// <param name="layers">图层集合，面板跟随它的选中项刷新。</param>
        /// <param name="dialog">输入框与错误提示的出口。</param>
        /// <param name="logger">日志出口。</param>
        public LayerSettingPanelViewModel(MapLayerCollection layers, IDialogService dialog, ILoggerAdapter logger)
        {
            Layers = layers ?? throw new ArgumentNullException(nameof(layers));
            this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
            this.logger = logger;
        }

        /// <summary>
        /// 图层集合。XAML 里的 <c>{Binding Layers.Selected}</c> 直接绑它。
        /// </summary>
        public MapLayerCollection Layers { get; }

        /// <summary>
        /// 图层名。保存时用于改名；与已有图层重名会提示且不改。
        /// </summary>
        public string LayerName
        {
            get => layerName;
            set => SetProperty(ref layerName, value);
        }

        /// <summary>
        /// 当前选择的标注信息。
        /// </summary>
        public LabelInfo Label
        {
            get => label;
            set => SetProperty(ref label, value);
        }

        /// <summary>
        /// 所有标注。
        /// </summary>
        public ObservableCollection<LabelInfo> Labels
        {
            get => labels;
            private set => SetProperty(ref labels, value);
        }

        /// <summary>
        /// 可作为唯一值 Key 的字段（<c>FieldInfo.CanBeRendererKey()</c>），已按原来的 Key 顺序排好。
        /// </summary>
        /// <remarks>
        /// 勾选状态变化时同时刷新 <see cref="IsAddKeyButtonEnabled"/> 与 <see cref="KeyFieldsComboBoxText"/>，
        /// 这两条就是原来 <c>[AlsoNotifyFor]</c> 与手写 <c>Notify</c> 的等价物。
        /// </remarks>
        public List<SelectableField> KeyFields
        {
            get => keyFields;
            private set
            {
                if (keyFields != null)
                {
                    foreach (SelectableField item in keyFields)
                    {
                        item.PropertyChanged -= KeyField_PropertyChanged;
                    }
                }
                if (SetProperty(ref keyFields, value))
                {
                    if (value != null)
                    {
                        foreach (SelectableField item in value)
                        {
                            item.PropertyChanged += KeyField_PropertyChanged;
                        }
                    }
                    OnPropertyChanged(nameof(KeyFieldsComboBoxText));
                    OnPropertyChanged(nameof(IsAddKeyButtonEnabled));
                }
            }
        }

        /// <summary>
        /// 唯一值字段组合框的显示内容。
        /// </summary>
        public string KeyFieldsComboBoxText => KeyFields == null
            ? "（未设置）"
            : string.Join(", ", KeyFields.Where(p => p.IsSelected).Select(p => p.ObjectData.DisplayName));

        /// <summary>
        /// 唯一值 Key 集合。第一项永远是 <see cref="DefaultKeyName"/>，保存时落到 <c>DefaultSymbol</c>。
        /// </summary>
        public ObservableCollection<KeySymbolPair> Keys { get; } = new ObservableCollection<KeySymbolPair>();

        /// <summary>
        /// 当前选择的唯一值 Key。
        /// </summary>
        public KeySymbolPair SelectedKey
        {
            get => selectedKey;
            set
            {
                if (SetProperty(ref selectedKey, value))
                {
                    OnPropertyChanged(nameof(IsChangeOrDeleteKeyButtonEnabled));
                }
            }
        }

        /// <summary>
        /// 是否可以新建/自动生成唯一值 Key：至少勾选了一个字段。
        /// </summary>
        public bool IsAddKeyButtonEnabled => KeyFields != null && KeyFields.Any(p => p.IsSelected);

        /// <summary>
        /// 是否可以修改/删除唯一值 Key：选中了非默认的 Key。
        /// </summary>
        public bool IsChangeOrDeleteKeyButtonEnabled => SelectedKey != null && SelectedKey.Key != DefaultKeyName;

        /// <summary>
        /// 手动配置渲染器时使用的原始 JSON。
        /// </summary>
        public string RendererRawJson
        {
            get => rendererRawJson;
            set => SetProperty(ref rendererRawJson, value);
        }

        /// <summary>
        /// 是否使用原始 JSON 配置渲染器。
        /// </summary>
        public bool RendererUseRawJson
        {
            get => rendererUseRawJson;
            set => SetProperty(ref rendererUseRawJson, value);
        }

        /// <summary>
        /// 分类按钮（“N 类”）是否可用。原来是 code-behind 直接给控件赋值，现在改成绑定。
        /// </summary>
        public bool IsClassesButtonEnabled
        {
            get => isClassesButtonEnabled;
            private set => SetProperty(ref isClassesButtonEnabled, value);
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        /// <summary>
        /// 配置 → 界面。选中图层为空时只清空字段列表，与原实现一致。
        /// </summary>
        public void LoadStyles()
        {
            IMapLayerInfo layer = Layers.Selected;
            if (layer == null)
            {
                KeyFields = null;
                return;
            }

            LayerName = layer.Name;
            LoadLabels();
            LoadRenderers(layer.Renderer);
        }

        /// <summary>
        /// 界面 → 配置。写入渲染器、标注与图层名，最后调用 <see cref="StyleUtility.ApplyStyle"/>。
        /// </summary>
        /// <remarks>
        /// 重名检查与 <c>ApplyStyle</c> 的失败提示文案保持原样；<c>ApplyStyle</c> 抛出的异常记日志后提示。
        /// </remarks>
        public async Task SaveStylesAsync()
        {
            IMapLayerInfo layer = Layers.Selected;
            if (layer == null)
            {
                // 界面上“应用样式”按钮在未选中图层时是禁用的；这里静默返回只为避免偶发的手快于刷新时抛 NRE
                return;
            }

            layer.Renderer.UseRawJson = RendererUseRawJson;
            layer.Renderer.RawJson = RendererRawJson;
            layer.Renderer.Symbols.Clear();
            layer.Renderer.KeyFieldName = string.Join('|', (KeyFields ?? Enumerable.Empty<SelectableField>())
                .Where(p => p.IsSelected)
                .Select(p => p.ObjectData.Name));
            foreach (KeySymbolPair keySymbol in Keys)
            {
                if (keySymbol.Key == DefaultKeyName)
                {
                    layer.Renderer.DefaultSymbol = keySymbol.Symbol;
                }
                else
                {
                    layer.Renderer.Symbols.Add(keySymbol.Key, keySymbol.Symbol);
                }
            }
            layer.Labels = [.. Labels];

            string newName = LayerName;
            if (newName != layer.Name)
            {
                if (Layers.Any(p => p.Name == newName))
                {
                    await dialog.ShowErrorAsync("该名称的文件已存在");
                }
                else
                {
                    layer.Name = newName;
                }
            }

            try
            {
                layer.ApplyStyle();
            }
            catch (Exception ex)
            {
                const string error = "图层样式加载失败";
                logger.Error(error, ex);
                await dialog.ShowErrorAsync(ex, error);
            }
        }

        /// <summary>
        /// 按当前地图比例尺设置标注的最小显示比例。
        /// </summary>
        public void SetLabelMinScale(double currentScale)
        {
            if (Label != null)
            {
                Label.MinScale = currentScale;
            }
        }

        /// <summary>
        /// 按当前地图比例尺设置图层的最小显示比例。
        /// </summary>
        public void SetLayerMinScale(double currentScale)
        {
            if (Layers.Selected != null)
            {
                Layers.Selected.Display.MinScale = currentScale;
            }
        }

        /// <summary>
        /// 按当前地图比例尺设置图层的最大显示比例。
        /// </summary>
        public void SetLayerMaxScale(double currentScale)
        {
            if (Layers.Selected != null)
            {
                Layers.Selected.Display.MaxScale = currentScale;
            }
        }

        #region 标注

        /// <summary>
        /// 新增一个标注并选中它。
        /// </summary>
        public void AddLabel()
        {
            Labels.Add(new LabelInfo());
            Label = Labels[^1];
        }

        /// <summary>
        /// 删除当前标注；若还有其它标注则选中第一条。
        /// </summary>
        public void RemoveLabel()
        {
            if (Label == null)
            {
                return;
            }
            Labels.Remove(Label);
            if (Labels.Count > 0)
            {
                Label = Labels[0];
            }
        }

        /// <summary>
        /// 标注的设置项与 JSON 互转。失败时提示“转换失败”，不抛给调用方。
        /// </summary>
        public async Task ConvertLabelAsync()
        {
            try
            {
                if (Label == null)
                {
                    throw new InvalidOperationException("不存在选中的Label");
                }

                if (Label.UseRawJson)
                {
                    LabelInfo newLabel = LabelDefinition.FromJson(Label.RawJson).ToLabelInfo();
                    int index = Labels.IndexOf(Label);
                    Labels[index] = newLabel;
                    Label = newLabel;
                }
                else
                {
                    Label.RawJson = Label.ToLabelDefinition().ToJson();
                    Label.UseRawJson = true;
                }
            }
            catch (Exception ex)
            {
                SetError("转换失败");
                await dialog.ShowErrorAsync(ex, "转换失败");
            }
        }

        #endregion

        #region 符号系统

        /// <summary>
        /// 单击“新建”按钮：输入分类名后新增一个 Key。
        /// </summary>
        public async Task CreateKeyAsync()
        {
            string key = await dialog.ShowInputAsync(GetKeyNameInputTitle());
            if (key == null)
            {
                return;
            }
            if (Keys.Any(p => p.Key == key))
            {
                await dialog.ShowErrorAsync("该分类已存在");
                return;
            }

            KeySymbolPair keySymbol = new KeySymbolPair(key, Layers.Selected.GetDefaultSymbol());
            Keys.Add(keySymbol);
            SelectedKey = keySymbol;
        }

        /// <summary>
        /// 单击“修改”按钮：输入分类名后改名；重名提示“该分类已存在”且不改。
        /// </summary>
        public async Task ChangeKeyAsync()
        {
            if (SelectedKey == null)
            {
                return;
            }
            string key = await dialog.ShowInputAsync(GetKeyNameInputTitle(), SelectedKey.Key);
            if (key == null)
            {
                return;
            }
            if (Keys.Any(p => p.Key == key))
            {
                await dialog.ShowErrorAsync("该分类已存在");
                return;
            }

            SelectedKey.Key = key;
        }

        /// <summary>
        /// 删除当前 Key，并把选择移回默认项。
        /// </summary>
        public void DeleteKey()
        {
            if (SelectedKey == null)
            {
                return;
            }
            Keys.Remove(SelectedKey);
            if (Keys.Count > 0)
            {
                SelectedKey = Keys[0];
            }
        }

        /// <summary>
        /// 清空所有字段的勾选，并恢复为只有默认 Key 的状态。
        /// </summary>
        public void ClearKeyFields()
        {
            if (KeyFields == null)
            {
                return;
            }
            foreach (SelectableField field in KeyFields)
            {
                field.IsSelected = false;
            }
            InitializeKeys(true);
        }

        /// <summary>
        /// 按勾选字段的唯一值自动生成 Key（各字段唯一值的笛卡尔积）。
        /// </summary>
        /// <remarks>
        /// 组合数超过 100 时只提示、不生成。生成前会先恢复成只有默认 Key，
        /// 与原来的 <c>InitializeKeys(true)</c> 顺序一致——超限时同样已经只剩默认项。
        /// </remarks>
        public async Task GenerateKeysAsync()
        {
            IMapLayerInfo layer = Layers.Selected;
            if (layer == null || KeyFields == null || !KeyFields.Any(p => p.IsSelected))
            {
                return;
            }

            InitializeKeys(true);

            // 生成每个字段的所有出现的属性值
            List<List<string>> keyses = new List<List<string>>();
            foreach (SelectableField key in KeyFields.Where(p => p.IsSelected))
            {
                List<string> keysOfThisField = (await GetUniqueFieldValuesAsync(key.ObjectData)).ToList();
                for (int i = 0; i < keysOfThisField.Count; i++)
                {
                    if (keysOfThisField[i] == "")
                    {
                        keysOfThisField[i] = "（空）";
                    }
                }
                keyses.Add(keysOfThisField);
            }

            // 生成笛卡尔积
            int count = keyses.Aggregate(1, (p, l) => p * l.Count);
            if (count > 100)
            {
                await dialog.ShowErrorAsync("唯一值的组合超过了100项，请手动设置");
                return;
            }
            List<string> keys = CartesianProduct(keyses).Select(x => string.Join("|", x)).ToList();

            // 分配 Symbol
            foreach (string key in keys)
            {
                if (!Keys.Any(p => p.Key == key))
                {
                    Keys.Add(new KeySymbolPair(key, layer.GetDefaultSymbol()));
                }
            }
        }

        /// <summary>
        /// 为每个 Key 生成一对随机颜色。
        /// </summary>
        public void GenerateRandomColors()
        {
            foreach (KeySymbolPair key in Keys)
            {
                key.Symbol.LineColor = GetRandomColor();
                key.Symbol.FillColor = GetRandomColor();
            }
        }

        /// <summary>
        /// 把当前选中符号的某个属性值批量写到其它分类的符号上。
        /// </summary>
        /// <remarks>
        /// 属性名来自视图里绑定表达式的 <c>ResolvedSourcePropertyName</c>，所以这里用反射按名字写值；
        /// 真正“改模型”的循环放在 ViewModel，视图只负责从视觉树找到控件、拿到属性名与当前值。
        /// </remarks>
        /// <param name="propertyName"><see cref="SymbolInfo"/> 的属性名。</param>
        /// <param name="value">要写入的属性值。</param>
        public void ApplySymbolPropertyToOtherKeys(string propertyName, object value)
        {
            if (string.IsNullOrEmpty(propertyName))
            {
                throw new ArgumentException("属性名为空", nameof(propertyName));
            }
            System.Reflection.PropertyInfo property = typeof(SymbolInfo).GetProperty(propertyName)
                ?? throw new ArgumentException($"符号没有属性 {propertyName}", nameof(propertyName));
            foreach (KeySymbolPair key in Keys.Where(p => p != SelectedKey))
            {
                property.SetValue(key.Symbol, value);
            }
        }

        /// <summary>
        /// 渲染器的设置项与 JSON 互转。失败时提示“转换失败”，不抛给调用方。
        /// </summary>
        public async Task ConvertRendererAsync()
        {
            IMapLayerInfo layer = Layers.Selected;
            if (layer == null)
            {
                return;
            }

            if (RendererUseRawJson)
            {
                try
                {
                    UniqueValueRendererInfo renderer = Renderer.FromJson(RendererRawJson).ToRendererInfo();
                    LoadRenderers(renderer);
                }
                catch (Exception ex)
                {
                    SetError("转换失败");
                    await dialog.ShowErrorAsync(ex, "转换失败");
                }
            }
            else
            {
                try
                {
                    RendererRawJson = layer.Layer.Renderer.ToJson();
                    RendererUseRawJson = true;
                }
                catch (Exception ex)
                {
                    SetError("转换失败");
                    await dialog.ShowErrorAsync(ex, "转换失败");
                }
            }
        }

        /// <summary>
        /// 生成多个集合的笛卡尔积，由 New Bing 编写。
        /// </summary>
        public static IEnumerable<IEnumerable<T>> CartesianProduct<T>(IEnumerable<IEnumerable<T>> sequences)
        {
            // base case:
            IEnumerable<IEnumerable<T>> result = new[] { Enumerable.Empty<T>() };
            foreach (IEnumerable<T> sequence in sequences)
            {
                // don't close over the loop variable (fixed in C# 5 BTW):
                IEnumerable<T> s = sequence;
                // recursive case: use SelectMany to build the new product out of the old one
                result =
                    from seq in result
                    from item in s
                    select seq.Concat(new[] { item });
            }
            return result;
        }

        /// <summary>
        /// 读取某个字段在图层里出现过的唯一值。
        /// </summary>
        /// <remarks>
        /// 生产实现走图层的统计查询；抽成可覆盖的方法是为了让单测能用纯内存的唯一值造出
        /// “组合数 ≤ 100 / &gt; 100”两种可控数据，不必依赖移动地理数据库。
        /// </remarks>
        protected virtual async Task<IReadOnlyList<string>> GetUniqueFieldValuesAsync(FieldInfo field)
        {
            IMapLayerInfo layer = Layers.Selected;
            if (layer == null)
            {
                return Array.Empty<string>();
            }
            object[] values = await layer.GetUniqueAttributeValues(field.Name);
            return values.Where(p => p != null).Select(p => p.ToString()).ToList();
        }

        /// <summary>
        /// 初始化所有 Key，恢复成只有默认 Key 的初始状态。
        /// </summary>
        /// <param name="canKeepDefaultKey">是否优先沿用当前的默认 Key。</param>
        /// <param name="layerRenderer">渲染器；为空时取当前选中图层的。</param>
        private void InitializeKeys(bool canKeepDefaultKey, UniqueValueRendererInfo layerRenderer = null)
        {
            layerRenderer ??= Layers.Selected?.Renderer;
            KeySymbolPair defaultSymbol;
            if (canKeepDefaultKey)
            {
                defaultSymbol = Keys.FirstOrDefault(p => p.Key == DefaultKeyName)//优先级1：本来的默认
                    ?? new KeySymbolPair(DefaultKeyName, layerRenderer?.DefaultSymbol//优先级2：定义的默认
                    ?? Layers.Selected?.GetDefaultSymbol());//优先级3：类型默认
            }
            else
            {
                defaultSymbol = new KeySymbolPair(DefaultKeyName,
                    layerRenderer?.DefaultSymbol ?? Layers.Selected?.GetDefaultSymbol());
            }
            Keys.Clear();
            Keys.Add(defaultSymbol);
            SelectedKey = Keys[0];
        }

        private void LoadLabels()
        {
            IMapLayerInfo layer = Layers.Selected;
            Labels = layer.Labels == null
                ? new ObservableCollection<LabelInfo>()
                : new ObservableCollection<LabelInfo>(layer.Labels);
            Label = Labels.Count > 0 ? Labels[0] : null;
        }

        private void LoadRenderers(UniqueValueRendererInfo renderer)
        {
            InitializeKeys(false, renderer);
            RendererUseRawJson = renderer.UseRawJson;
            RendererRawJson = renderer.RawJson;
            foreach (KeyValuePair<string, SymbolInfo> symbol in renderer.Symbols)
            {
                Keys.Add(new KeySymbolPair(symbol.Key, symbol.Value));
            }
            SelectedKey = Keys.First(p => p.Key == DefaultKeyName);
            List<string> keys = renderer.KeyFieldName?.Split('|', StringSplitOptions.RemoveEmptyEntries).ToList() ?? [];

            KeyFields = Layers.Selected?.Fields
                ?.Where(p => p.CanBeRendererKey())
                ?.OrderBy(p =>
                {
                    if (keys.Contains(p.Name))
                    {
                        return keys.IndexOf(p.Name);
                    }
                    return int.MaxValue;
                })
                ?.Select(p => new SelectableField(p, keys.Contains(p.Name)))
                ?.ToList();

            IsClassesButtonEnabled = Layers.Selected != null;
        }

        private void KeyField_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(SelectableField.IsSelected))
            {
                OnPropertyChanged(nameof(IsAddKeyButtonEnabled));
                OnPropertyChanged(nameof(KeyFieldsComboBoxText));
            }
        }

        private string GetKeyNameInputTitle()
        {
            bool multiFields = KeyFields != null && KeyFields.Count(p => p.IsSelected) > 1;
            return "请输入分类名" + (multiFields ? "，多个字段的分类名之间使用“|”隔开" : "");
        }

        /// <summary>
        /// 获取一个随机颜色。
        /// </summary>
        private Color GetRandomColor()
        {
            int r = random.Next(255);
            int g = random.Next(255);
            int b = random.Next(255);
            b = (r + g > 400) ? r + g - 400 : b;
            b = (b > 255) ? 255 : b;
            return Color.FromArgb(255, r, g, b);
        }

        #endregion
    }

    /// <summary>
    /// 唯一值字段的可勾选项。
    /// </summary>
    /// <remarks>
    /// 绑定的属性名（<c>ObjectData</c> / <c>IsSelected</c>）与原来的
    /// 桌面端工程里那个 <c>SelectableObject&lt;FieldInfo&gt;</c> 一致，所以 XAML 的路径不用改。
    /// 该类型不能直接复用桌面端工程里的那个：共享层不引用桌面端工程（依赖方向相反），
    /// 本批也不允许搬动那个文件。这里用 <c>SetProperty</c> 显式通知，
    /// 不再依赖 Fody 织入。
    /// </remarks>
    public sealed class SelectableField : ObservableObject
    {
        private bool isSelected;

        /// <summary>
        /// 创建可勾选的字段项。
        /// </summary>
        public SelectableField(FieldInfo objectData, bool isSelected = false)
        {
            ObjectData = objectData ?? throw new ArgumentNullException(nameof(objectData));
            this.isSelected = isSelected;
        }

        /// <summary>
        /// 字段信息。
        /// </summary>
        public FieldInfo ObjectData { get; }

        /// <summary>
        /// 是否勾选。
        /// </summary>
        public bool IsSelected
        {
            get => isSelected;
            set => SetProperty(ref isSelected, value);
        }
    }
}
