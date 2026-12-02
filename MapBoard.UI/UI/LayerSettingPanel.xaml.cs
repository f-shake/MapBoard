using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Panels;
using MapBoard.UI.Component;
using MapBoard.UI.Services;
using iNKORE.UI.WPF.Modern.Controls;
using System;
using System.ComponentModel;
using System.Linq;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using LayerCollection = MapBoard.Model.LayerCollection;

namespace MapBoard.UI
{
    /// <summary>
    /// 图层设置面板。状态与配置读写都在 <see cref="LayerSettingPanelViewModel"/>；
    /// 这里只保留没有绑定等价物的控件操作：
    /// 手风琴互斥展开、字段菜单与表达式光标插入、符号“应用到所有类型”的视觉树反查，
    /// 以及把地图当前比例尺作为参数传给 ViewModel。
    /// </summary>
    public partial class LayerSettingPanel : UserControlBase
    {
        private readonly ISettingsService settings;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        private MainMapView mapView;

        public LayerSettingPanel()
        {
            // UserControlBase 的构造函数会把 DataContext 设成控件自身。ViewModel 要等 Initialize()
            // 注入地图之后才建，这期间继承 this 会为每个已迁走的属性记一条“找不到路径”的绑定错误
            // （与 ExtensionPanelBase 的做法一致）。Initialize() 里再换成 ViewModel。
            DataContext = null;

            settings = AppServices.GetRequiredService<ISettingsService>();
            dialog = AppServices.GetRequiredService<IDialogService>();
            logger = AppServices.GetService<ILoggerAdapter>();
            InitializeComponent();
            Fonts = [.. FontFamily.FamilyNames.Values];

            //20251114发现问题关键是在标签WhereClause的TextBox的MaxLines属性，设置了就出问题l
            //FixExpanderProblems();
        }

        /// <summary>
        /// 面板的状态与逻辑。
        /// </summary>
        public LayerSettingPanelViewModel ViewModel { get; private set; }

        /// <summary>
        /// 所有支持的字体。
        /// </summary>
        public string[] Fonts { get; }

        /// <summary>
        /// 初始化面板。
        /// </summary>
        /// <param name="mapView">地图视图。只用于订阅图层集合变化与读取当前比例尺。</param>
        public void Initialize(MainMapView mapView)
        {
            this.mapView = mapView;
            ViewModel = new LayerSettingPanelViewModel(mapView.Layers, dialog, logger)
            {
                Settings = settings,
            };
            DataContext = ViewModel;
            LoadStyles();
            mapView.Layers.LayerPropertyChanged += Layers_LayerPropertyChanged;
            mapView.Layers.PropertyChanged += Layers_PropertyChanged;
        }

        /// <summary>
        /// 配置 → 界面。ViewModel 负责状态，字段菜单只能在这里重建（菜单项是控件）。
        /// </summary>
        public void LoadStyles()
        {
            ViewModel?.LoadStyles();
            LoadLabelFieldsMenu();
        }

        /// <summary>
        /// 界面 → 配置。保留原来的同步签名，主窗口的“应用样式”按钮直接调用它。
        /// </summary>
        public Task SaveStyles()
        {
            return ViewModel?.SaveStylesAsync() ?? Task.CompletedTask;
        }

        /// <summary>
        /// 如果选中的图层加载完成，重载面板。
        /// </summary>
        private void Layers_LayerPropertyChanged(object sender, LayerCollection.LayerPropertyChangedEventArgs e)
        {
            if (e.Layer == ViewModel.Layers.Selected && e.PropertyName == nameof(IMapLayerInfo.IsLoaded))
            {
                LoadStyles();
            }
        }

        /// <summary>
        /// 如果选择了新的图层，重载面板。
        /// </summary>
        private void Layers_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(MapLayerCollection.Selected))
            {
                LoadStyles();
            }
        }

        /// <summary>
        /// 单击展开面板：手动实现手风琴效果（互斥展开 + 按行号改行高）。
        /// </summary>
        private void Expander_Expanded(object sender, RoutedEventArgs e)
        {
            Expander expander = sender as Expander;
            foreach (var ex in grdExpanders.Children.OfType<Expander>().Where(p => p != sender))
            {
                ex.IsExpanded = false;
            }
            for (int i = 0; i < grdExpanders.Children.Count; i++)
            {
                grdExpanders.RowDefinitions[i].Height = Grid.GetRow(expander) == i ? new GridLength(1, GridUnitType.Star) : GridLength.Auto;
            }
        }

        private void FixExpanderProblems()
        {
            //不知道是WPF的BUG，还是 iNKORE（原 ModernWpf）的BUG，Expander控件，特别是标签的Expander，
            //在收起时会导致页面其他地方的ScrollViewer无法滚动，并且右上角菜单显示错位、界面异常卡顿、CPU高占用。
            //一开始只是在单位的ThinkPad等低配电脑上出现，后来在Surface Pro 7+和雷神aibook14Air也出现了。
            //通过隐藏不同控件来排查问题的方式，最终发现问题出现标签的Expander上。
            //只要标签的Expander展开，页面其他地方就可以滚动，收起后就不行了。
            //所以通过手动在收起时隐藏内容来解决这个问题。
            //但根本原因仍然为止。
            //20250912
            var expanders = grdExpanders.Children.OfType<Expander>();
            foreach (var expander in expanders)
            {
                (expander.Content as FrameworkElement).Visibility = Visibility.Collapsed;
                expander.Expanded += (s, e) =>
                {
                    (expander.Content as FrameworkElement).Visibility = Visibility.Visible;
                };
                expander.Collapsed +=async (s, e) =>
                {
                    IsHitTestVisible = false;
                    await Task.Delay(300);
                    (expander.Content as FrameworkElement).Visibility = Visibility.Collapsed;
                    IsHitTestVisible = true;
                };
            }
        }

        /// <summary>
        /// 加载标注中字段名菜单。菜单项被点击时把 <c>$feature.字段名</c> 插入表达式输入框并移动光标，
        /// 这是纯控件操作，留在视图。
        /// </summary>
        private void LoadLabelFieldsMenu()
        {
            menuFields.Items.Clear();
            IMapLayerInfo layer = ViewModel?.Layers?.Selected;
            if (layer?.Fields == null)
            {
                return;
            }
            foreach (FieldInfo field in layer.Fields)
            {
                MenuItem item = new MenuItem()
                {
                    Tag = field.Name,
                    Header = $"{field.DisplayName}（{field.Name}）"
                };
                item.Click += (s, e) =>
                {
                    txtExpression.SelectedText = $"$feature.{(s as MenuItem).Tag as string}";
                    txtExpression.SelectionStart = txtExpression.SelectionStart + txtExpression.SelectionLength;
                };
                menuFields.Items.Add(item);
            }
        }

        /// <summary>
        /// 单击新增标注按钮。
        /// </summary>
        private void AddLabelButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.AddLabel();
        }

        /// <summary>
        /// 标注的设置项和JSON互转。
        /// </summary>
        private async void ConvertLabelButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.ConvertLabelAsync();
        }

        /// <summary>
        /// 单击移除标注按钮。
        /// </summary>
        private void RemoveLabelButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.RemoveLabel();
        }

        /// <summary>
        /// 单击设置显示比例按钮。当前比例尺只能从地图视图读，所以由这里作为参数传给 ViewModel。
        /// </summary>
        private void SetScaleButton_Click(object sender, RoutedEventArgs e)
        {
            double scale = mapView.MapScale;
            switch ((sender as Button).Tag as string)
            {
                case "label":
                    ViewModel.SetLabelMinScale(scale);
                    break;

                case "min":
                    ViewModel.SetLayerMinScale(scale);
                    break;

                case "max":
                    ViewModel.SetLayerMaxScale(scale);
                    break;
            }
        }

        /// <summary>
        /// 唯一值字段如果被选择，就取消所有选择，因为这是一个多选框（控件 hack，留在视图）。
        /// </summary>
        private void ComboBox_SelectionChanged(object sender, SelectionChangedEventArgs e)
        {
            (sender as ComboBox).SelectedItem = null;
        }

        /// <summary>
        /// 单击修改唯一值Key按钮。
        /// </summary>
        private async void ChangeKeyButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.ChangeKeyAsync();
        }

        /// <summary>
        /// 单击清除唯一值Key按钮。
        /// </summary>
        private void ClearKeyFieldButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.ClearKeyFields();
        }

        /// <summary>
        /// 渲染器的设置项和JSON互转。
        /// </summary>
        private async void ConvertRendererButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.ConvertRendererAsync();
        }

        /// <summary>
        /// 单击创建唯一值Key按钮。
        /// </summary>
        private async void CreateKeyButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.CreateKeyAsync();
        }

        /// <summary>
        /// 单击删除唯一值Key按钮。
        /// </summary>
        private void DeleteKeyButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.DeleteKey();
        }

        /// <summary>
        /// 自动生成全部Key。
        /// </summary>
        private async void GenerateKeyButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.GenerateKeysAsync();
        }

        /// <summary>
        /// 单击为每个唯一值生成随机颜色按钮。
        /// </summary>
        private void GenerateRandomColorButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.GenerateRandomColors();
        }

        /// <summary>
        /// “应用到所有类型”菜单项。
        /// </summary>
        /// <remarks>
        /// 这段必须留在视图：它靠 <c>Popup.PlacementTarget</c> 反查左侧控件，再用绑定表达式的
        /// <c>ResolvedSourcePropertyName</c> 拿到 <see cref="SymbolInfo"/> 的属性名——全是视觉树与绑定元数据。
        /// 真正改模型的循环交给 <see cref="LayerSettingPanelViewModel.ApplySymbolPropertyToOtherKeys"/>。
        /// </remarks>
        private async void SymbolMoreButtonMenuItem_Click(object sender, RoutedEventArgs e)
        {
            try
            {
                Button btn = (((sender as MenuItem).Parent as MenuFlyoutPresenter)
                .Parent as System.Windows.Controls.Primitives.Popup)
                .PlacementTarget as Button;

                var parentGrid = btn.Parent as Grid;
                var leftControl = parentGrid.Children.OfType<Control>()
                    .Where(p => Grid.GetRow(p) == Grid.GetRow(btn) && Grid.GetColumn(p) == 2)
                    .FirstOrDefault();
                if (leftControl != null)
                {
                    DependencyProperty controlProperty = leftControl switch
                    {
                        TextBox => TextBox.TextProperty,
                        ColorPickerTextBox => ColorPickerTextBox.ColorBrushProperty,
                        ComboBox => ComboBox.SelectedIndexProperty,
                        _ => throw new NotImplementedException()
                    };

                    var selectedSymbol = leftControl.DataContext as SymbolInfo;
                    string propertyName = leftControl.GetBindingExpression(controlProperty).ResolvedSourcePropertyName;
                    System.Reflection.PropertyInfo dataProperty = typeof(SymbolInfo).GetProperty(propertyName)
                        ?? throw new Exception($"找不到符号属性 {propertyName}");
                    object value = dataProperty.GetValue(selectedSymbol);

                    await Task.Run(() => ViewModel.ApplySymbolPropertyToOtherKeys(propertyName, value));
                }
                else
                {
                    throw new Exception("找不到左侧控件");
                }
            }
            catch (Exception ex)
            {
                await dialog.ShowErrorAsync(ex, "应用属性失败");
            }
        }
    }
}
