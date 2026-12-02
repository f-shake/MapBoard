using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Query;
using MapBoard.ViewModels;
using MapBoard.Views.Hosting;
using System.Diagnostics;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 图层查询的内容视图。
/// </summary>
/// <remarks>
/// 标题栏与“查询/取消”按钮由 <see cref="NativeDialogHost"/> 提供，这里只有正文：
/// 自定义 SQL 开关、条件行列表与 SQL 编辑框。查询成功时由宿主关闭对话框并在地图上选中结果，
/// 查询失败则把错误写进正文里的红字、对话框保持打开。
/// </remarks>
public partial class LayerQueryView : ContentView
{
    private readonly IMapLayerInfo layer;

    public LayerQueryView(IMapLayerInfo layer)
    {
        InitializeComponent();
        this.layer = layer;
        BindingContext = new LayerQueryViewModel(layer);
    }

    /// <summary>
    /// 显示图层查询对话框。
    /// </summary>
    /// <param name="layer">要查询的图层。</param>
    /// <returns>true 表示点“查询”且查询成功（或用户选择关闭）；false 表示取消或查询失败。</returns>
    public static Task<bool> ShowAsync(IMapLayerInfo layer)
    {
        LayerQueryView view = new(layer);
        return NativeDialogHost.ShowAsync(view, new DialogOptions
        {
            Title = "图层查询",
            PrimaryText = "查询",
            SecondaryText = "取消",
        }, view.QueryAsync);
    }

    private async Task<bool> QueryAsync()
    {
        LayerQueryViewModel viewModel = (LayerQueryViewModel)BindingContext;
        IsEnabled = false;
        try
        {
            ErrorLabel.Text = string.Empty;
            ErrorLabel.IsVisible = false;

            string sql = viewModel.UseSql ? viewModel.Sql : QuerySqlBuilder.Build(viewModel.Items);
            Debug.WriteLine("图层查询SQL：" + sql);
            var result = (await layer.QueryFeaturesAsync(new Esri.ArcGISRuntime.Data.QueryParameters
            {
                WhereClause = sql,
            })).ToList();

            if (result.Count == 0)
            {
                // 与旧弹窗一致：选“修改条件”留在对话框里继续改，选“关闭”才关掉
                return !await MainPage.Current.DisplayAlert("查询", "没有查询到任何要素", "修改条件", "关闭");
            }

            if (!await MainPage.Current.DisplayAlert("查询", $"查询到{result.Count}个要素", "查看结果", "修改条件"))
            {
                return false;
            }

            MainMapView.Current.SearchOverlay.ShowSearchResult(layer, result);
            return true;
        }
        catch (Exception ex)
        {
            ErrorLabel.Text = $"查询失败：{ex.Message}";
            ErrorLabel.IsVisible = true;
            return false;
        }
        finally
        {
            IsEnabled = true;
        }
    }
}
