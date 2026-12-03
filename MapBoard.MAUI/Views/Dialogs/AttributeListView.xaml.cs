using System.Globalization;
using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services;
using MapBoard.Views.Hosting;
using Microsoft.Extensions.DependencyInjection;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 单个要素的属性列表正文。标题栏与“应用/取消/关闭”按钮由 <see cref="NativeDialogHost"/> 负责。
/// </summary>
/// <remarks>
/// 三种用途沿用旧弹窗的语义：<see cref="AttributeTableType.Create"/> 与 <see cref="AttributeTableType.Edit"/>
/// 点“应用”才写回要素，<see cref="AttributeTableType.View"/> 只有“关闭”且不写回。
/// 属性集合、写回与空日期恢复都在 <see cref="AttributeListViewModel"/>；这里只做控件事件转发与宿主调用。
/// 行宽按对话框宽度自适应，不再写死 300 与 80/200 的列宽。
/// </remarks>
public partial class AttributeListView : ContentView
{
    private const double RowHeight = 52;
    private const double MaxListHeight = 520;

    public AttributeListView(AttributeListViewModel viewModel)
    {
        ArgumentNullException.ThrowIfNull(viewModel);

        InitializeComponent();
        BindingContext = viewModel;

        // 宿主把正文套在原生 ScrollView 里，CollectionView 在其中拿不到有限高度，必须给一个明确高度；
        // 属性字段通常只有几行到十几行，超过上限时由列表自身滚动。
        AttributeCollectionView.HeightRequest = Math.Min(viewModel.RowCount * RowHeight, MaxListHeight);
    }

    public enum AttributeTableType
    {
        Create,
        Edit,
        View,
    }

    /// <summary>
    /// 以原生对话框显示属性列表。
    /// </summary>
    /// <param name="feature">要编辑或查看的要素。</param>
    /// <param name="type">新建、编辑或只读查看。</param>
    /// <returns>true 表示点了“应用”并写回了要素；只读时点“关闭”也返回 true；地图还没就绪时返回 false。</returns>
    public static Task<bool> ShowAsync(Feature feature, AttributeTableType type)
    {
        ArgumentNullException.ThrowIfNull(feature);

        // 对话框不是 XAML 子视图、没有父视图可以注入依赖，只能在入口处从组合根取服务。
        IMapViewAccessor accessor = GetServices().GetRequiredService<IMapViewAccessor>();
        MainMapView mapView = accessor.Active;
        if (mapView == null)
        {
            // 地图还没建好（例如 Activity 正在重建）：按“什么都没发生”处理，不抛异常让调用方崩掉。
            return Task.FromResult(false);
        }

        IMapLayerInfo layerInfo = mapView.Layers.Find(feature.FeatureTable.Layer)
            ?? throw new InvalidOperationException("找不到要素对应的图层");

        var viewModel = new AttributeListViewModel(layerInfo, feature, ToMode(type));
        var view = new AttributeListView(viewModel);
        bool readOnly = type == AttributeTableType.View;
        Func<Task<bool>> onPrimary = readOnly ? null : view.ApplyAsync;

        return NativeDialogHost.ShowAsync(
            view,
            new DialogOptions
            {
                Title = readOnly ? "属性" : "编辑属性",
                PrimaryText = readOnly ? "关闭" : "应用",
                SecondaryText = readOnly ? null : "取消",
                MaxWidth = 560,
            },
            onPrimary);
    }

    private static IServiceProvider GetServices()
    {
        return CompositionRoot.Container;
    }

    private static AttributeListMode ToMode(AttributeTableType type)
    {
        return type switch
        {
            AttributeTableType.Create => AttributeListMode.Create,
            AttributeTableType.Edit => AttributeListMode.Edit,
            AttributeTableType.View => AttributeListMode.View,
            _ => throw new ArgumentOutOfRangeException(nameof(type)),
        };
    }

    private Task<bool> ApplyAsync()
    {
        (BindingContext as AttributeListViewModel)?.Apply();
        return Task.FromResult(true);
    }

    /// <summary>
    /// 只为日期类型的行挂 <see cref="DatePicker.Date"/> 绑定。
    /// </summary>
    /// <remarks>
    /// 五种编辑器都建出来、仅用 IsVisible 隐藏时，非日期行的 DatePicker 一样会参与绑定：
    /// 它初始化时会把默认的“今天”写回 <see cref="FeatureAttribute.DateValue"/>，
    /// 而该 setter 对非日期字段直接抛 NotSupportedException。
    /// </remarks>
    private void DatePicker_Loaded(object sender, EventArgs e)
    {
        if (sender is not DatePicker picker || picker.BindingContext is not FeatureAttribute attribute)
        {
            return;
        }

        if (attribute.Type != FieldInfoType.Date)
        {
            return;
        }

        picker.SetBinding(DatePicker.DateProperty, new Binding(nameof(FeatureAttribute.DateValue), converter: new DateOnlyToDateTimeConverter()));
    }

    private void DatePicker_Focused(object sender, FocusEventArgs e)
    {
        if (sender is DatePicker { BindingContext: FeatureAttribute attribute }
            && BindingContext is AttributeListViewModel viewModel)
        {
            viewModel.MarkDateTouched(attribute);
        }
    }
}

/// <summary>
/// 在 <see cref="MapBoard.Model.FeatureAttribute.DateValue"/>（DateOnly）与 <see cref="DatePicker.Date"/>（DateTime）之间转换。
/// </summary>
public class DateOnlyToDateTimeConverter : IValueConverter
{
    public object Convert(object value, Type targetType, object parameter, CultureInfo culture)
    {
        return value is DateOnly date ? date.ToDateTime(TimeOnly.MinValue) : DateTime.Today;
    }

    public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture)
    {
        return value is DateTime dateTime ? DateOnly.FromDateTime(dateTime) : null;
    }
}
