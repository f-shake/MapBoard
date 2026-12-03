using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services;
using MapBoard.Views.Hosting;
using Microsoft.Extensions.DependencyInjection;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 属性表正文（全屏原生对话框）。标题栏与“关闭”按钮由 <see cref="NativeDialogHost"/> 负责。
/// </summary>
/// <remarks>
/// D83：字段多时列宽不再无限压缩，而是保持 <see cref="MinColumnWidth"/> 的下限，横向滚动查看全部列。
/// 表头与表体都在同一个二维滚动容器里（外层横向、内层纵向），两轴共用同一份内容，天然对齐。
/// 代价是行不再虚拟化：表格在代码里按当前页的行构造。分页默认 50 条（上限 1000），
/// 这个取舍在 B11 清单与底账 D83 里有记录。
/// </remarks>
public partial class AttributeTableView : ContentView
{
    /// <summary>
    /// 列宽下限（dp）。低于这个宽度表头和值都会被裁得看不清，改为横向滚动。
    /// </summary>
    private const double MinColumnWidth = 120;

    private const double PagePadding = 16;
    private const double SelectColumnWidth = 64;
    private const double RowHeight = 44;

    private readonly AttributeTableViewModel viewModel;

    private bool loadStarted;

    private double cellWidth = MinColumnWidth;

    public AttributeTableView(AttributeTableViewModel viewModel)
    {
        this.viewModel = viewModel ?? throw new ArgumentNullException(nameof(viewModel));

        InitializeComponent();
        BindingContext = viewModel;
        viewModel.PropertyChanged += ViewModel_PropertyChanged;
        RebuildTable();
    }

    /// <summary>
    /// 以全屏原生对话框显示属性表。
    /// </summary>
    /// <param name="layer">属性表对应的图层。</param>
    /// <param name="features">要显示的要素；为空时查询图层全部要素。</param>
    /// <returns>对话框关闭时返回 false（属性表没有“应用”语义）；地图还没就绪时也返回 false。</returns>
    public static Task<bool> ShowAsync(IMapLayerInfo layer, IList<Feature> features = null)
    {
        ArgumentNullException.ThrowIfNull(layer);

        IServiceProvider services = GetServices();
        IMapViewAccessor accessor = services.GetRequiredService<IMapViewAccessor>();
        if (accessor.Active == null)
        {
            // 地图还没建好（例如 Activity 正在重建）：按“什么都没发生”处理，不抛异常让调用方崩掉。
            return Task.FromResult(false);
        }

        var viewModel = new AttributeTableViewModel(
            layer,
            features,
            services.GetRequiredService<IDialogService>(),
            services.GetRequiredService<ILoadingService>(),
            feature =>
            {
                // “选择”的语义：在地图上选中该要素并收起属性表。地图动作留在视图侧。
                // 点按钮时再取一次 Active，避免对话框开着期间地图页重建后拿到旧视图。
                accessor.Active?.SelectFeature(feature);
                NativeDialogHost.CloseCurrent();
            });

        var view = new AttributeTableView(viewModel);
        var result = NativeDialogHost.ShowAsync(
            view,
            new DialogOptions
            {
                Title = "属性表",
                PrimaryText = null,
                SecondaryText = "关闭",
                FullScreen = true,
            });

        // 宿主的 ShowCore 是投递到主线程队列执行的，这里紧随其后排队开始加载，
        // 保证进度框叠在已经出现的属性表上；不依赖 MAUI 的 Loaded 事件在原生对话框里按时触发。
        MainThread.BeginInvokeOnMainThread(() =>
        {
            _ = view.LoadOnceAsync();
        });
        return result;
    }

    protected override void OnSizeAllocated(double width, double height)
    {
        base.OnSizeAllocated(width, height);
        double newWidth = ComputeCellWidth(width);
        if (Math.Abs(newWidth - cellWidth) > 0.5)
        {
            cellWidth = newWidth;
            RebuildTable();
        }
    }

    private static IServiceProvider GetServices()
    {
        return CompositionRoot.Container;
    }

    private async Task LoadOnceAsync()
    {
        if (loadStarted)
        {
            return;
        }

        loadStarted = true;
        bool loaded = await viewModel.LoadAsync();
        if (!loaded)
        {
            // 失败提示已由 VM 通过 IDialogService 弹出；属性表没有可显示的数据，直接收起。
            NativeDialogHost.CloseCurrent();
        }
    }

    private void ViewModel_PropertyChanged(object sender, System.ComponentModel.PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(AttributeTableViewModel.CurrentPageItems)
            or nameof(AttributeTableViewModel.Fields)
            or "")
        {
            RebuildTable();
        }
    }

    /// <summary>
    /// 字段少时按可用宽度均分（铺满一屏）；字段多到每列不足下限时保持下限，交给横向滚动。
    /// </summary>
    private double ComputeCellWidth(double width)
    {
        int fieldCount = viewModel.Fields?.Count ?? 0;
        if (fieldCount == 0 || width <= 0)
        {
            return MinColumnWidth;
        }
        double available = width - PagePadding - SelectColumnWidth;
        if (available <= 0)
        {
            return MinColumnWidth;
        }
        return Math.Max(MinColumnWidth, available / fieldCount);
    }

    /// <summary>
    /// 按当前页的行重建表格。表头与每行都用同一套列定义，保证对齐。
    /// </summary>
    private void RebuildTable()
    {
        IReadOnlyList<MapBoard.Model.FieldInfo> fields = viewModel.Fields;
        if (fields == null || fields.Count == 0)
        {
            return;
        }

        TableGrid.Children.Clear();
        TableGrid.RowDefinitions.Clear();
        TableGrid.ColumnDefinitions.Clear();

        for (int i = 0; i < fields.Count; i++)
        {
            TableGrid.ColumnDefinitions.Add(new ColumnDefinition(new GridLength(cellWidth)));
        }
        TableGrid.ColumnDefinitions.Add(new ColumnDefinition(new GridLength(SelectColumnWidth)));

        AddHeaderRow(fields);

        if (viewModel.CurrentPageItems != null)
        {
            foreach (FeatureAttributeCollection item in viewModel.CurrentPageItems)
            {
                AddDataRow(fields.Count, item);
            }
        }

        TableGrid.WidthRequest = fields.Count * cellWidth + SelectColumnWidth;
    }

    private void AddHeaderRow(IReadOnlyList<MapBoard.Model.FieldInfo> fields)
    {
        int row = TableGrid.RowDefinitions.Count;
        TableGrid.RowDefinitions.Add(new RowDefinition(new GridLength(RowHeight)));

        for (int i = 0; i < fields.Count; i++)
        {
            var label = new Label
            {
                Text = fields[i].DisplayName,
                FontAttributes = FontAttributes.Bold,
                LineBreakMode = LineBreakMode.TailTruncation,
                MaxLines = 1,
                Padding = new Thickness(2, 0),
                VerticalOptions = LayoutOptions.Center,
            };
            TableGrid.Add(label, i, row);
        }
    }

    private void AddDataRow(int fieldCount, FeatureAttributeCollection item)
    {
        int row = TableGrid.RowDefinitions.Count;
        TableGrid.RowDefinitions.Add(new RowDefinition(new GridLength(RowHeight)));

        IReadOnlyList<MapBoard.Model.FeatureAttribute> attributes = item.Attributes;
        for (int i = 0; i < fieldCount; i++)
        {
            var label = new Label
            {
                Text = i < attributes.Count ? attributes[i].Value?.ToString() ?? string.Empty : string.Empty,
                LineBreakMode = LineBreakMode.TailTruncation,
                MaxLines = 1,
                Padding = new Thickness(2, 0),
                VerticalOptions = LayoutOptions.Center,
            };
            TableGrid.Add(label, i, row);
        }

        var selectButton = new Button
        {
            Text = "选择",
            FontSize = 13,
            Padding = 0,
            HeightRequest = RowHeight,
            BackgroundColor = Colors.Transparent,
            CommandParameter = item.Feature,
        };
        if (viewModel.SelectFeatureCommand != null)
        {
            selectButton.Command = viewModel.SelectFeatureCommand;
        }
        selectButton.SetAppThemeColor(Button.TextColorProperty, Colors.Green, Colors.LightGreen);
        TableGrid.Add(selectButton, fieldCount, row);
    }
}
