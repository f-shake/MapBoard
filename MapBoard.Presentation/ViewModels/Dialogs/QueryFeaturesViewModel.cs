using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.Threading;
using MapBoard.Util;
using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 查询要素。查询参数与执行在这里；取图形、字段菜单与遮罩留给 View。
    /// </summary>
    public class QueryFeaturesViewModel : ViewModelBase
    {
        private readonly IMapInteractionService interaction;
        private readonly MapLayerCollection layers;
        private readonly IDialogService dialog;
        private readonly ILoggerAdapter logger;

        private IMapLayerInfo layer;

        public QueryFeaturesViewModel(IMapInteractionService interaction, MapLayerCollection layers, IDialogService dialog, ILoggerAdapter logger)
        {
            this.interaction = interaction;
            this.layers = layers;
            this.dialog = dialog;
            this.logger = logger;
        }

        /// <summary>
        /// 可选图层的集合（下拉框的数据源）。
        /// </summary>
        public MapLayerCollection Layers => layers;

        /// <summary>
        /// 指定的图层。图层更改后由 View 更新字段菜单。
        /// </summary>
        public IMapLayerInfo Layer
        {
            get => layer;
            set => SetProperty(ref layer, value);
        }

        /// <summary>
        /// 查询参数。
        /// </summary>
        public QueryParameters Parameters { get; } = new QueryParameters();

        /// <summary>
        /// 显示在组合框中的字符串到空间关系枚举的映射。
        /// </summary>
        public Dictionary<string, SpatialRelationship> Str2SpatialRelationships { get; } = new Dictionary<string, SpatialRelationship>()
        {
            ["相交（Intersects）"] = SpatialRelationship.Intersects,
            ["相等（Equals）"] = SpatialRelationship.Equals,
            ["相离（Disjoint）"] = SpatialRelationship.Disjoint,
            ["接触（Touches）"] = SpatialRelationship.Touches,
            ["横跨（Corsses）"] = SpatialRelationship.Crosses,
            ["内部（Within）"] = SpatialRelationship.Within,
            ["包含（Contains）"] = SpatialRelationship.Contains,
            ["覆盖（Overlaps）"] = SpatialRelationship.Overlaps,
        };

        /// <summary>
        /// 清除图形筛选条件。
        /// </summary>
        public void CancelGeometry()
        {
            Parameters.Geometry = null;
            OnPropertyChanged(nameof(Parameters));
        }

        /// <summary>
        /// 设置图形筛选条件。
        /// </summary>
        public void SetGeometry(Geometry geometry)
        {
            Parameters.Geometry = geometry;
            OnPropertyChanged(nameof(Parameters));
        }

        /// <summary>
        /// 弹出 SQL 构造对话框并写回 WHERE 子句。
        /// </summary>
        public async Task BuildSqlAsync()
        {
            if (Layer == null)
            {
                await dialog.ShowErrorAsync("请先选择图层");
                return;
            }
            if (Layer.Fields.Length == 0)
            {
                await dialog.ShowErrorAsync("该图层不含任何字段");
                return;
            }
            string sql = await dialog.ShowQuerySqlBuilderAsync(Layer);
            if (sql != null)
            {
                Parameters.WhereClause = sql;
                OnPropertyChanged(nameof(Parameters));
            }
        }

        /// <summary>
        /// 执行查询。
        /// </summary>
        /// <remarks>
        /// D49：查询前强制把图层设为可见，查询结束（无论成败）恢复原值。
        /// 注意可见性一变就会同步写 layers.json，这是原实现的代价，本批不额外优化。
        /// </remarks>
        public async Task QueryAsync()
        {
            if (Layer == null)
            {
                await dialog.ShowErrorAsync("请先选择图层");
                return;
            }
            bool wasVisible = Layer.LayerVisible;
            Layer.LayerVisible = true;
            try
            {
                FeatureQueryResult result = await Layer.QueryFeaturesAsync(Parameters);
                // 结果是 ArcGIS 的要素，必须在 UI 线程枚举；命中数可能上万，分批让出（B7）
                List<Feature> features = await UiThreadBatcher.MapAsync(result, p => p);
                if (features.Count > 0)
                {
                    await interaction.SelectFeaturesAsync(features, true);
                    Envelope extent = GeometryEngine.CombineExtents(features.Select(p => p.Geometry));
                    if (extent != null)
                    {
                        await interaction.ZoomToGeometryAsync(extent);
                    }
                }
                else
                {
                    await dialog.ShowInfoAsync("查询", "没有找到任何符合条件的结果");
                }
            }
            finally
            {
                if (Layer != null)
                {
                    Layer.LayerVisible = wasVisible;
                }
            }
        }

        /// <inheritdoc />
        public override bool Validate() => true;
    }
}
