using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services;
using MapBoard.Views.Hosting;
using Microsoft.Extensions.DependencyInjection;
using System.Diagnostics;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Views.Dialogs;

/// <summary>
/// 图层查询的内容视图。
/// </summary>
/// <remarks>
/// 标题栏与“查询/取消”按钮由 <see cref="NativeDialogHost"/> 提供，这里只有正文：
/// 自定义 SQL 开关、条件行列表与 SQL 编辑框（状态与命令都在 <see cref="LayerQueryViewModel"/>）。
/// 查询成功时由宿主关闭对话框并在地图上选中结果，查询失败则把错误写进正文里的红字、对话框保持打开。
/// 提示统一走 <see cref="IDialogService"/>，不再直接调用页面的系统提示框。
/// </remarks>
public partial class LayerQueryView : ContentView
{
    private readonly IMapLayerInfo layer;

    private readonly IDialogService dialog;

    private readonly IMapViewAccessor accessor;

    public LayerQueryView(IMapLayerInfo layer, IDialogService dialog, IMapViewAccessor accessor)
    {
        this.layer = layer ?? throw new ArgumentNullException(nameof(layer));
        this.dialog = dialog ?? throw new ArgumentNullException(nameof(dialog));
        this.accessor = accessor ?? throw new ArgumentNullException(nameof(accessor));

        InitializeComponent();
        BindingContext = new LayerQueryViewModel(layer);
    }

    /// <summary>
    /// 显示图层查询对话框。
    /// </summary>
    /// <param name="layer">要查询的图层。</param>
    /// <returns>true 表示点“查询”且查询成功（或用户选择关闭）；false 表示取消或查询失败。</returns>
    public static Task<bool> ShowAsync(IMapLayerInfo layer)
    {
        ArgumentNullException.ThrowIfNull(layer);

        IServiceProvider services = CompositionRoot.Container;
        LayerQueryView view = new(
            layer,
            services.GetRequiredService<IDialogService>(),
            services.GetRequiredService<IMapViewAccessor>());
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
            viewModel.ClearQueryError();

            string sql = viewModel.BuildSql();
            if (sql == null)
            {
                // 没有可查询字段、或自定义 SQL 为空：错误文案已写进正文，留在对话框里等用户修正
                return false;
            }
            Debug.WriteLine("图层查询SQL：" + sql);
            var result = (await layer.QueryFeaturesAsync(new Esri.ArcGISRuntime.Data.QueryParameters
            {
                WhereClause = sql,
            })).ToList();

            if (result.Count == 0)
            {
                // 与旧弹窗一致：选“修改条件”留在对话框里继续改，选“关闭”才关掉；动作表取消也留在原地。
                int noResultChoice = await dialog.ShowActionSheetAsync(
                    "没有查询到任何要素",
                    new[] { "修改条件", "关闭" },
                    "取消");
                return noResultChoice == 1;
            }

            // 下标 0=查看结果、1=修改条件、-1=取消。用动作表而不是“是/否”提示，保住原来两个自定义按钮的语义。
            int choice = await dialog.ShowActionSheetAsync(
                $"查询结果：共 {result.Count} 个要素",
                new[] { "查看结果", "修改条件" },
                "取消");
            if (choice != 0)
            {
                return false;
            }

            // 把结果画到地图上是视图侧的地图控件操作，服务只提供“当前地图视图”的入口。
            accessor.Active?.SearchOverlay?.ShowSearchResult(layer, result);
            return true;
        }
        catch (Exception ex)
        {
            viewModel.ReportQueryError($"查询失败：{ex.Message}");
            return false;
        }
        finally
        {
            IsEnabled = true;
        }
    }
}
