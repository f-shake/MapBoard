using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System;
using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 查询要素对话框。查询参数与执行在 <see cref="QueryFeaturesViewModel"/>；
    /// 这里保留取图形、字段菜单、遮罩与窗口显隐。
    /// </summary>
    public partial class QueryFeaturesDialog : DialogWindowBase
    {
        public QueryFeaturesDialog(Window owner, MainMapView mapView, IMapLayerInfo layer) : base(owner)
        {
            MapView = mapView;
            ViewModel = new QueryFeaturesViewModel(
                mapView.Interaction,
                mapView.Layers,
                AppServices.GetRequiredService<IDialogService>(),
                AppServices.GetService<ILoggerAdapter>());
            InitializeComponent();
            DataContext = ViewModel;
            ViewModel.Layer = layer;
            ViewModel.PropertyChanged += ViewModel_PropertyChanged;
            UpdateMenu(layer);
        }

        /// <summary>
        /// 地图
        /// </summary>
        public MainMapView MapView { get; }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public QueryFeaturesViewModel ViewModel { get; }

        /// <inheritdoc />
        protected override void OnClosed(EventArgs e)
        {
            base.OnClosed(e);
            ViewModel.PropertyChanged -= ViewModel_PropertyChanged;
        }

        private void ViewModel_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(ViewModel.Layer))
            {
                UpdateMenu(ViewModel.Layer);
            }
        }

        private async void BuildSqlButton_Click(object sender, RoutedEventArgs e)
        {
            await ViewModel.BuildSqlAsync();
        }

        /// <summary>
        /// 单击清除图形筛选条件按钮
        /// </summary>
        private void CancelGeometryButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.CancelGeometry();
        }

        /// <summary>
        /// 单击选择图形子按钮
        /// </summary>
        private void ChooseGeometryButton_Click(iNKORE.UI.WPF.Modern.Controls.SplitButton sender, iNKORE.UI.WPF.Modern.Controls.SplitButtonClickEventArgs args)
        {
            ChooseGeometryButton_Click(sender, (RoutedEventArgs)null);
        }

        /// <summary>
        /// 单击选择图形按钮
        /// </summary>
        private async void ChooseGeometryButton_Click(object sender, RoutedEventArgs e)
        {
            // 隐藏本窗口并激活主窗口
            Hide();
            GetWindow(MapView).Activate();
            try
            {
                Geometry g = ((sender as FrameworkElement).Tag as string) switch
                {
                    "1" => await MapView.Interaction.GetRectangleAsync(),
                    "2" => await MapView.Interaction.GetPolygonAsync(),
                    "3" => await MapView.Interaction.GetPolylineAsync(),
                    "4" => await MapView.Interaction.GetPointAsync(),
                    "5" => await MapView.Interaction.GetMultiPointAsync(),
                    _ => throw new NotSupportedException(),
                };
                if (g != null)
                {
                    ViewModel.SetGeometry(g);
                }
            }
            catch (Exception ex)
            {
                App.Log.Error("选取范围失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "选取范围失败");
            }
            finally
            {
                Visibility = Visibility.Visible;
            }
        }

        /// <summary>
        /// 单击查询按钮
        /// </summary>
        private async void QueryButton_Click(object sender, RoutedEventArgs e)
        {
            if (ViewModel.Layer == null)
            {
                await CommonDialog.ShowErrorDialogAsync("请先选择图层");
                return;
            }
            if (Owner is not MainWindow main)
            {
                await CommonDialog.ShowErrorDialogAsync("查询窗口的宿主不是主窗口");
                return;
            }
            try
            {
                IsEnabled = false;
                await main.DoAsync(async () => await ViewModel.QueryAsync(), "正在查询");
            }
            catch (Exception ex)
            {
                App.Log.Error("查询要素失败", ex);
                await CommonDialog.ShowErrorDialogAsync(ex, "查询失败");
            }
            finally
            {
                IsEnabled = true;
            }
        }

        private void UpdateMenu(IMapLayerInfo value)
        {
            menuFields.Items.Clear();
            if (value != null)
            {
                foreach (FieldInfo field in value.Fields)
                {
                    MenuItem menu = new MenuItem()
                    {
                        Header = field.DisplayName,
                        Tag = field.Name
                    };
                    menu.Click += (s, e) =>
                    {
                        string text = (s as MenuItem).Tag as string;
                        txtWhere.SelectedText = text;
                    };

                    menuFields.Items.Add(menu);
                }
            }
        }
    }
}
