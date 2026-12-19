using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading.Tasks;
using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Wpf.Dialog;
using MapBoard.UI.Dialog;
using MapBoard.UI.Services;
using MapBoard.Util;
using MapBoard.Wpf.CommonDialog;

using System.Windows;
using System.Windows.Controls;
using MapBoard.Mapping;
using iNKORE.UI.WPF.Modern.Controls;
using ListView = System.Windows.Controls.ListView;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.IO;
using System.IO;
using MapBoard.Wpf;

namespace MapBoard.UI.Menu
{
    public class LayerListPanelHelper
    {
        /// <summary>
        /// 关联的<see cref="ListView"/>
        /// </summary>
        private readonly ListView list;

        private readonly ISettingsService settings;

        private readonly IFolderPaths folderPaths;

        private readonly DialogFactory dialogFactory;

        private readonly MapViewPanelServices panelServices;

        public LayerListPanelHelper(ListView list, MainWindow win, MainMapView mapView, ISettingsService settings, IFolderPaths folderPaths, DialogFactory dialogFactory, MapViewPanelServices panelServices)
        {
            this.list = list;
            MainWindow = win;
            MapView = mapView;
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.folderPaths = folderPaths ?? throw new ArgumentNullException(nameof(folderPaths));
            this.dialogFactory = dialogFactory ?? throw new ArgumentNullException(nameof(dialogFactory));
            this.panelServices = panelServices ?? throw new ArgumentNullException(nameof(panelServices));
        }

        /// <summary>
        /// 主窗口
        /// </summary>
        public MainWindow MainWindow { get; }

        /// <summary>
        /// 地图
        /// </summary>
        public MainMapView MapView { get; }

        /// <summary>
        /// 显示右键菜单
        /// </summary>
        public void ShowContextMenu()
        {
            ContextMenu menu = new ContextMenu();

            // D63：占位项背后只有配置 DTO，没有可操作的图层对象，只给「删除」
            if (list.SelectedItem is UnloadedLayerEntry unloadedEntry)
            {
                AddToMenu(menu, "删除", () => DeleteUnloadedLayerAsync(unloadedEntry));
                menu.IsOpen = true;
                return;
            }

            // 列表里可能混着占位项，转为纯真实图层的集合再走原有菜单
            MapLayerInfo[] layers = list.SelectedItems.OfType<MapLayerInfo>().ToArray();
            // 单选时以实际选中的图层为准；Layers.Selected 在占位项/多选时可能已经是空的
            IMapLayerInfo layer = layers.Length == 1 ? layers[0] : MapView.Layers.Selected;
            if (list.SelectedItems.Count == 1)//单选
            {
                //menu.Items.Add(new MenuItem()
                //{
                //    IsEnabled = false,
                //    Header = new TextBlock()
                //    {
                //        Text = MapLayerInfo.Types.GetDescription(layer.Type),
                //        FontSize = 14,
                //        FontWeight = FontWeights.Bold,
                //        Foreground = App.Current.FindResource("SystemControlForegroundBaseHighBrush") as System.Windows.Media.Brush,
                //        TextAlignment = TextAlignment.Center,
                //        Margin = new Thickness(0, 0, 0, 24)
                //    }
                //});
                if (layer == null)
                {
                    // 选中的对象已经不在图层集合里，没有可展示的菜单
                }
                else if (!layer.IsLoaded)
                {
                    AddToMenu(menu, "删除", () => DeleteLayersAsync(layers));
                    AddToMenu(menu, "重新加载", () => ReloadLayerAsync(layer));
                }
                else
                {
                    // 查看与显示
                    if (layer.NumberOfFeatures > 0)
                    {
                        AddToMenu(menu, "缩放到图层", () => ZoomToLayerAsync(layer));
                    }
                    AddToMenuDirect(menu, "样式设置", () => ShowStyleDialogAsync(layer));
                    AddToMenu<IMapLayerInfo>(menu, "筛选显示图形", layer, SetDefinitionExpression, !string.IsNullOrEmpty(layer.DefinitionExpression));

                    menu.Items.Add(new Separator());

                    // 数据与查询
                    AddToMenu(menu, "属性表", () => ShowAttributeTableAsync(layer));
                    AddToMenu(menu, "查询要素", () => QueryAsync(layer));
                    if (layer.CanEdit)
                    {
                        AddToMenu<IMapLayerInfo>(menu, "操作历史记录", layer, OpenHistoryDialog);
                        if (layer.NumberOfFeatures > 0)
                        {
                            MenuItem subMenu = new MenuItem()
                            {
                                Header = "地理分析",
                                Items = {
                                    new MenuItem { Header = "正在加载" }
                                }
                            };
                            menu.Items.Add(subMenu);
                            // D36：菜单构造时不再全量查询要素；第一次展开「地理分析」时才查，
                            // 子菜单先显示「正在加载」，查完再替换成真正的分析项。
                            bool isGeoAnalysisLoaded = false;
                            subMenu.SubmenuOpened += async (s, e) =>
                            {
                                if (isGeoAnalysisLoaded)
                                {
                                    return;
                                }
                                // 先置标记再查询：展开事件可能在查询未完成时再次触发
                                isGeoAnalysisLoaded = true;
                                try
                                {
                                    Feature[] features = await layer.GetAllFeaturesAsync();
                                    subMenu.Items.Clear();
                                    var menuHelper = new FeatureLayerMenuHelper(MainWindow, MapView, layer, features, dialogFactory);
                                    foreach (var item in menuHelper.GetEditMenus(header => $"正在进行{header}操作"))
                                    {
                                        subMenu.Items.Add(item);
                                    }
                                }
                                catch (Exception ex)
                                {
                                    // Debug 构建没有全局异常处理，async void 里的异常必须自己兜住
                                    App.Log.Error("加载地理分析菜单失败", ex);
                                    subMenu.Items.Clear();
                                    subMenu.Items.Add(new MenuItem { Header = "加载失败" });
                                }
                            };
                        }
                    }

                    menu.Items.Add(new Separator());

                    // 复制、导入与导出
                    AddToMenu(menu, "建立副本", () => CreateCopyAsync(layer));
                    AddToMenu(menu, "复制图形到", () => CopyFeaturesAsync(layer));
                    AddToMenu(menu, "复制样式到", () => CopyStylesAsync(layer));
                    AddToMenu(menu, "导出到新图层", () => ExportAsync(layer));
                    if (layer is IMapLayerInfo e && layer.CanEdit)
                    {
                        var menuImport = new MenuItem() { Header = "导入" };
                        menu.Items.Add(menuImport);
                        if (layer.GeometryType == GeometryType.Polyline
                            || layer.GeometryType == GeometryType.Point
                            || layer.GeometryType == GeometryType.Multipoint)
                        {
                            AddToMenu(menuImport, "GPX轨迹文件",
                                () => IOUtility.GetImportFeaturePath(ImportLayerType.Gpx, MainWindow),
                                p => IOUtility.ImportGpxToLayerAsync(MainWindow, p, e, MapView, folderPaths, settings),
                                "正在导入GPX轨迹文件");
                        }
                    }
                    var menuExport = new MenuItem() { Header = "导出" };
                    menu.Items.Add(menuExport);
                    AddToMenu(menuExport, "图层包（*.mblpkg）",
                        () => IOUtility.GetExportLayerPath(layer, ExportLayerType.LayerPackge, MainWindow),
                        p => IOUtility.ExportLayerAsync(MainWindow, p, layer, MapView.Layers, ExportLayerType.LayerPackge, settings),
                        "正在导出图层包");
                    AddToMenu(menuExport, "KML打包文件（*.kmz）",
                        () => IOUtility.GetExportLayerPath(layer, ExportLayerType.KML, MainWindow),
                        p => IOUtility.ExportLayerAsync(MainWindow, p, layer, MapView.Layers, ExportLayerType.KML, settings),
                        "正在导出KML打包文件");
                    AddToMenu(menuExport, "GeoJSON文件（*.geojson）",
                        () => IOUtility.GetExportLayerPath(layer, ExportLayerType.GeoJSON, MainWindow),
                        p => IOUtility.ExportLayerAsync(MainWindow, p, layer, MapView.Layers, ExportLayerType.GeoJSON, settings),
                        "正在导出GeoJSON文件");
                    AddToMenu(menuExport, "OpenLayers网络地图（文件夹）",
                        () => IOUtility.GetExportLayerPath(layer, ExportLayerType.OpenLayers, MainWindow),
                        p => ExportOpenLayersLayer(layer, p),
                    "正在导出OpenLayers网络地图");
                    AddToMenu(menuExport, "Shapefile（*.shp）",
                        () => IOUtility.GetExportLayerPath(layer, ExportLayerType.Shapefile, MainWindow),
                        p => IOUtility.ExportLayerAsync(MainWindow, p, layer, MapView.Layers, ExportLayerType.Shapefile, settings),
                    "正在导出Shapefile");
                    AddToMenu(menuExport, "CSV属性表（*.csv）",
                        () => IOUtility.GetExportLayerPath(layer, ExportLayerType.Csv, MainWindow),
                        p => IOUtility.ExportLayerAsync(MainWindow, p, layer, MapView.Layers, ExportLayerType.Csv, settings),
                    "正在导出CSV属性表");
                    AddToMenu(menuExport, "CSV坐标表（*.csv）",
                        () => IOUtility.GetExportLayerPath(layer, ExportLayerType.CsvXY, MainWindow),
                        p => IOUtility.ExportLayerAsync(MainWindow, p, layer, MapView.Layers, ExportLayerType.CsvXY, settings),
                    "正在导出CSV坐标表");

                    menu.Items.Add(new Separator());

                    // 图层列表操作
                    AddToMenuDirect(menu, "新建图层", CreateLayerAsync);
                    AddToMenuDirect(menu, "浏览模式", BrowseMode);

                    menu.Items.Add(new Separator());

                    // 删除与属性放在最下方
                    AddToMenu(menu, "删除", () => DeleteLayersAsync(layers));
                    menu.Items.Add(new Separator());
                    AddToMenu<IMapLayerInfo>(menu, "属性", layer, EditLayerAsync);
                }
            }
            else//多选
            {
                if (layers.Length > 1
                    && layers.All(p => p.IsLoaded)
                    && layers.Select(p => p.GeometryType).Distinct().Count() == 1)
                {
                    AddToMenu(menu, "合并", () => LayerUtility.UnionAsync(layers, MapView.Layers));
                }
                if (layers.Length > 0)
                {
                    AddToMenu(menu, "删除", () => DeleteLayersAsync(layers));
                }
            }
            if (menu.Items.Count > 0)
            {
                menu.IsOpen = true;
            }
        }

        /// <summary>
        /// 图层列表空白处的右键菜单。
        /// </summary>
        public void ShowEmptyContextMenu()
        {
            if (MapView?.Layers == null)
            {
                return;
            }
            ContextMenu menu = new ContextMenu();
            AddToMenuDirect(menu, "新建图层", CreateLayerAsync);
            AddToMenuDirect(menu, "浏览模式", BrowseMode);
            menu.IsOpen = true;
        }

        /// <summary>
        /// 打开样式设置对话框。
        /// </summary>
        private async Task ShowStyleDialogAsync(IMapLayerInfo layer)
        {
            MapView.Layers.Selected = layer;
            LayerStyleDialog dialog = dialogFactory.Create<LayerStyleDialog>(MapView, layer, panelServices);
            await dialog.ShowAsync();
        }

        /// <summary>
        /// 新建可编辑图层。
        /// </summary>
        private async Task CreateLayerAsync()
        {
            await CreateLayerDialog.OpenCreateDialog<MgdbMapLayerInfo>(MapView.Layers, dialogFactory);
            MapView.Layers.Save();
        }

        /// <summary>
        /// 进入浏览模式（取消选中图层）。
        /// </summary>
        private Task BrowseMode()
        {
            MapView.Layers.Selected = null;
            return Task.CompletedTask;
        }

        /// <summary>
        /// 添加一个不显示“正在处理”遮罩的菜单项，供直接打开对话框的动作使用。
        /// </summary>
        private void AddToMenuDirect(ItemsControl menu, string header, Func<Task> func)
        {
            MenuItem item = new MenuItem() { Header = header };
            item.Click += async (p1, p2) =>
            {
                try
                {
                    await func();
                }
                catch (Exception ex)
                {
                    App.Log.Error("任务执行失败", ex);
                    await CommonDialog.ShowErrorDialogAsync(ex);
                }
            };
            menu.Items.Add(item);
        }

        /// <summary>
        /// 如果<paramref name="layer"/>是类型<typeparamref name="T"/>，那么就新增一个菜单项
        /// </summary>
        /// <typeparam name="T"></typeparam>
        /// <param name="menu"></param>
        /// <param name="header"></param>
        /// <param name="layer"></param>
        /// <param name="func"></param>
        /// <param name="isChecked"></param>
        private void AddToMenu<T>(ItemsControl menu, string header, IMapLayerInfo layer, Func<T, Task> func, bool? isChecked = null) where T : class
        {
            if (layer is T)
            {
                AddToMenu(menu, header, () => func(layer as T), isChecked);
            }
        }

        /// <summary>
        /// 新增菜单项
        /// </summary>
        /// <param name="menu"></param>
        /// <param name="header"></param>
        /// <param name="func"></param>
        /// <param name="isChecked"></param>
        private void AddToMenu(ItemsControl menu, string header, Func<Task> func, bool? isChecked = null)
        {
            MenuItem item = new MenuItem() { Header = header };
            if (isChecked.HasValue)
            {
                item.IsCheckable = isChecked.Value;//没开的时候也没必要设置可选择了
                item.IsChecked = isChecked.Value;
            }
            item.Click += async (p1, p2) =>
            {
                try
                {
                    await MainWindow.DoAsync(func, "正在处理");
                }
                catch (Exception ex)
                {
                    App.Log.Error("任务执行失败", ex);
                    await CommonDialog.ShowErrorDialogAsync(ex);
                }
            };
            menu.Items.Add(item);
        }

        /// <summary>
        /// 新增子菜单项
        /// </summary>
        /// <param name="menu"></param>
        /// <param name="header"></param>
        /// <param name="getPath"></param>
        /// <param name="func"></param>
        /// <param name="message"></param>
        private void AddToMenu(ItemsControl menu, string header, Func<string> getPath, Func<string, Task> func, string message)
        {
            MenuItem item = new MenuItem() { Header = header };
            item.Click += async (p1, p2) =>
            {
                try
                {
                    string path = getPath();
                    if (path != null)
                    {
                        await MainWindow.DoAsync(async () => await func(path), message);
                    }
                }
                catch (Exception ex)
                {
                    App.Log.Error("任务执行失败", ex);
                    await CommonDialog.ShowErrorDialogAsync(ex);
                }
            };
            menu.Items.Add(item);
        }

        /// <summary>
        /// 复制要素
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task CopyFeaturesAsync(IMapLayerInfo layer)
        {
            SelectLayerDialog dialog = dialogFactory.Create<SelectLayerDialog>(MapView.Layers,
                (MapLayerInfo p) => p.CanEdit && p.GeometryType == MapView.Layers.Selected.GeometryType
                , true);
            if (await dialog.ShowAsync() == ContentDialogResult.Primary)
            {
                await LayerUtility.CopyAllFeaturesAsync(layer, dialog.ViewModel.SelectedLayer as IMapLayerInfo);
            }
        }

        /// <summary>
        /// 复制样式
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task CopyStylesAsync(IMapLayerInfo layer)
        {
            SelectLayerDialog dialog = dialogFactory.Create<SelectLayerDialog>(MapView.Layers, (MapLayerInfo p) => true, true);
            if (await dialog.ShowAsync() == ContentDialogResult.Primary)
            {
                LayerUtility.CopyStyles(layer, dialog.ViewModel.SelectedLayer);
                dialog.ViewModel.SelectedLayer.ApplyStyle();
            }
        }

        /// <summary>
        /// 建立副本
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task CreateCopyAsync(IMapLayerInfo layer)
        {
            var check = await CommonDialog.ShowCheckBoxDialogAsync("请选择副本类型",
                    new CheckDialogItem[]
                {
              new  CheckDialogItem("样式",null,false,true),
               new CheckDialogItem("字段",null){Tag=1 },
               new CheckDialogItem("所有图形",null){Tag=2}
                }, true);
            if (check != null)
            {
                bool includeFields = check.Any(p => 1.Equals(p.Tag));
                bool includeFeatures = check.Any(p => 2.Equals(p.Tag));
                await LayerUtility.CreateCopyAsync(layer, MapView.Layers, includeFeatures, includeFields);
            }
        }

        /// <summary>
        /// 删除图层
        /// </summary>
        /// <param name="layers"></param>
        /// <returns></returns>
        private async Task DeleteLayersAsync(IList<IMapLayerInfo> layers)
        {
            // 用传入集合判断而不是 list.SelectedItems.Count：多选里可能只有占位项，
            // 那时真实图层集合是空的，不能当成“有选中项”往下走
            if (layers == null || layers.Count == 0)
            {
                SnakeBar.ShowError("没有选择任何图层");
                return;
            }
            var watch = System.Diagnostics.Stopwatch.StartNew();
            // 两阶段：先把所有图层的数据删完并提交，全部成功之后才动内存与界面。
            // 这样中途失败时数据库回滚、界面保持原样，“已回滚”才名副其实（D16/D57）
            Geodatabase geodatabase = MobileGeodatabase.Current;
            bool ownTransaction = geodatabase != null && !geodatabase.IsInTransaction;
            if (ownTransaction)
            {
                geodatabase.BeginTransaction();
            }
            try
            {
                // 第一阶段：只删数据
                foreach (IMapLayerInfo layer in layers)
                {
                    await layer.DeleteAsync();
                }
                if (ownTransaction)
                {
                    geodatabase.CommitTransaction();
                }
            }
            catch (Exception ex)
            {
                if (ownTransaction && geodatabase.IsInTransaction)
                {
                    geodatabase.RollbackTransaction();
                }
                App.Log.Error("删除图层失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "删除图层失败，未做任何更改");
                return;
            }
            // 第二阶段：数据已删，同步内存与视图
            try
            {
                foreach (IMapLayerInfo layer in layers)
                {
                    MapView.Layers.RemoveFromMemory(layer);
                }
                MapView.Layers.Save();
            }
            catch (Exception ex)
            {
                App.Log.Error("删除图层后刷新界面失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "图层数据已删除，但界面刷新失败，请重启程序");
                return;
            }
            App.Log.Info($"删除图层耗时：图层={layers.Count}，总计={watch.ElapsedMilliseconds}ms");
        }

        /// <summary>
        /// 删除一条加载失败的占位记录（D63）。只删配置、不删数据库表，随后立即落盘。
        /// </summary>
        private async Task DeleteUnloadedLayerAsync(UnloadedLayerEntry entry)
        {
            try
            {
                MapView.Layers.RemoveUnloaded(entry);
                try
                {
                    MapView.Layers.Save();
                }
                catch
                {
                    // 与 LayerListPanel 的那条路径一致：落盘失败就回滚占位，保证弹框文案属实（D63）
                    MapView.Layers.RestoreUnloaded(entry);
                    throw;
                }
                App.Log.Info($"已删除加载失败的图层配置：{entry.Name ?? entry.Layer?.SourceName}");
            }
            catch (Exception ex)
            {
                App.Log.Error("删除加载失败的图层配置失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "删除图层失败，未做任何更改");
            }
        }

        /// <summary>
        /// 导出图层
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task ExportAsync(IMapLayerInfo layer)
        {
            ExportLayerDialog dialog = dialogFactory.Create<ExportLayerDialog>(MapView.Layers, layer, MapView.Map.OperationalLayers);
            await dialog.ShowAsync();
        }

        /// <summary>
        /// 导出为OpenLayers
        /// </summary>
        /// <param name="layer"></param>
        /// <param name="path"></param>
        /// <returns></returns>
        private async Task ExportOpenLayersLayer(IMapLayerInfo layer, string path)
        {
            try
            {
                var baseLayers = settings.BaseLayers
                .Where(p => p.Enable && p.Visible && p.Type == BaseLayerType.WebTiledLayer)
                .Select(p => p.Path);
                await Exporter.ExportOpenlayersAsync(path, layer, baseLayers, Directory.GetFiles("res/openlayers"));

                IOUtility.ShowExportedSnackbarAndClickToOpenFolder(path, MainWindow);
            }
            catch (Exception ex)
            {
                App.Log.Error("导出失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "导出失败");
            }
        }

        /// <summary>
        /// 打开操作历史记录
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task OpenHistoryDialog(IMapLayerInfo layer)
        {
            await Task.Yield();
            var dialog = FeatureHistoryDialog.Get(MainWindow, layer, MapView, dialogFactory);
            dialog.BringToFront();
        }

        /// <summary>
        /// 查询图层
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task QueryAsync(IMapLayerInfo layer)
        {
            if (layer.NumberOfFeatures == 0)
            {
                await CommonDialog.ShowErrorDialogAsync("该图层没有任何要素");
                return;
            }
            var dialog = dialogFactory.Create<QueryFeaturesDialog>(MainWindow, MapView, layer);
            dialog.BringToFront();
        }

        /// <summary>
        /// 重新加载图层
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task ReloadLayerAsync(IMapLayerInfo layer)
        {
            await MainWindow.DoAsync(async () =>
            {
                try
                {
                    await layer.ReloadAsync(MapView.Layers);
                }
                catch (Exception ex)
                {
                    App.Log.Error("加载图层失败", ex);
                    await CommonDialog.ShowErrorDialogAsync(ex, "加载失败");
                }
            }, "正在重新加载图层");
        }


        /// <summary>
        /// 设置显示内容，定义表达式
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private Task SetDefinitionExpression(IMapLayerInfo layer)
        {
            DefinitionExpressionDialog dialog = DefinitionExpressionDialog.Get(MainWindow, layer, MapView, dialogFactory);
            dialog.Show();
            return Task.CompletedTask;
        }

        /// <summary>
        /// 设置Shapefile图层部分属性
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        public async Task EditLayerAsync(IMapLayerInfo layer)
        {
            MapView.Selection.ClearSelection();
            await CreateLayerDialog.OpenEditDialog(MapView.Layers, MapView.Map.OperationalLayers, layer, dialogFactory);
            MapView.Layers.Save();
        }

        /// <summary>
        /// 显示属性表
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task ShowAttributeTableAsync(IMapLayerInfo layer)
        {
            var dialog = AttributeTableDialog.Get(MainWindow, layer, MapView, dialogFactory);
            try
            {
                await MainWindow.DoAsync(dialog.LoadAsync, "正在加载属性表");
            }
            catch (Exception ex)
            {
                App.Log.Error("加载属性失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "加载属性失败");
                return;
            }
            dialog.BringToFront();
        }

        /// <summary>
        /// 缩放到图层
        /// </summary>
        /// <param name="layer"></param>
        /// <returns></returns>
        private async Task ZoomToLayerAsync(IMapLayerInfo layer)
        {
            try
            {
                await MapView.ZoomToGeometryAsync(await layer.QueryExtentAsync(new QueryParameters()), settings);
            }
            catch (Exception ex)
            {
                App.Log.Error("缩放失败，可能是不构成有面积的图形", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "缩放失败，可能是不构成有面积的图形");
            }
        }
    }
}
