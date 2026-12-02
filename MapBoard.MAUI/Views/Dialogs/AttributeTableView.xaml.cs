using System.Diagnostics;
using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.ViewModels;
using MapBoard.Views.Hosting;
using Microsoft.Maui.ApplicationModel;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 属性表正文（全屏原生对话框）。标题栏与“关闭”按钮由 <see cref="NativeDialogHost"/> 负责。
/// </summary>
/// <remarks>
/// 表头与表体各用一个 <see cref="CollectionView"/>：表头横向、表体纵向，不再用 ScrollView 套列表，
/// 纵向虚拟化保持有效。列宽由 <see cref="CellWidth"/> 统一给出，表头与表体必然对齐。
/// </remarks>
public partial class AttributeTableView : ContentView
{
    /// <summary>
    /// 表头与表体共用的列宽（dp）。随对话框宽度与字段数自适应。
    /// </summary>
    public static readonly BindableProperty CellWidthProperty = BindableProperty.Create(
        nameof(CellWidth),
        typeof(double),
        typeof(AttributeTableView),
        120d);

    private const double PagePadding = 16;
    private const double SelectColumnWidth = 64;
    private const double SelectColumnSpacing = 8;
    private const string LoadingMessage = "正在加载属性表";

    private bool loadStarted;

    public AttributeTableView(IMapLayerInfo layer, IList<Feature> features = null)
    {
        ArgumentNullException.ThrowIfNull(layer);

        InitializeComponent();

        Layer = layer;
        Features = features;

        var viewModel = new AttributeTableViewModel();
        BindingContext = viewModel;
        viewModel.SelectFeatureCommand = new Command<Feature>(feature =>
        {
            MainMapView.Current.SelectFeature(feature);
            NativeDialogHost.CloseCurrent();
        });

        HeaderCollectionView.ItemsSource = layer.Fields;
    }

    public IMapLayerInfo Layer { get; }

    public IList<Feature> Features { get; }

    public double CellWidth
    {
        get => (double)GetValue(CellWidthProperty);
        private set => SetValue(CellWidthProperty, value);
    }

    /// <summary>
    /// 以全屏原生对话框显示属性表。
    /// </summary>
    /// <param name="layer">属性表对应的图层。</param>
    /// <param name="features">要显示的要素；为空时查询图层全部要素。</param>
    /// <returns>对话框关闭时返回 false（属性表没有“应用”语义）。</returns>
    public static Task<bool> ShowAsync(IMapLayerInfo layer, IList<Feature> features = null)
    {
        var view = new AttributeTableView(layer, features);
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
        UpdateCellWidth(width);
    }

    private async Task LoadOnceAsync()
    {
        if (loadStarted)
        {
            return;
        }

        loadStarted = true;
        await LoadAsync();
    }

    private async Task LoadAsync()
    {
        var progress = ProgressPopup.Show(LoadingMessage);
        string errorMessage = null;
        try
        {
            var features = Features;
            if (features == null)
            {
                features = (await Layer.QueryFeaturesAsync(new QueryParameters())).ToList();
            }

            var viewModel = (AttributeTableViewModel)BindingContext;
            viewModel.Attributes = [.. features.Select(feature => FeatureAttributeCollection.FromFeature(Layer, feature))];
            EmptyLabel.IsVisible = viewModel.Attributes.Count == 0;
            UpdateCellWidth(Width);
        }
        catch (Exception ex)
        {
            Debug.WriteLine($"加载属性表失败：{ex}");
            errorMessage = ex.Message;
        }
        finally
        {
            progress?.Close();
        }

        if (errorMessage != null)
        {
            await MainPage.Current.DisplayAlert("加载属性失败", errorMessage, "关闭");
            NativeDialogHost.CloseCurrent();
        }
    }

    private void UpdateCellWidth(double pageWidth)
    {
        var fieldCount = Layer?.Fields?.Length ?? 0;
        var available = pageWidth - PagePadding - SelectColumnWidth - SelectColumnSpacing;
        if (fieldCount == 0 || available <= 0)
        {
            return;
        }

        var newWidth = available / fieldCount;
        if (Math.Abs(CellWidth - newWidth) > 0.5)
        {
            CellWidth = newWidth;
        }
    }
}
