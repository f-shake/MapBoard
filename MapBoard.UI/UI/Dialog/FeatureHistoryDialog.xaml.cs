using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using System;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 要素历史对话框。撤销算法在 <see cref="FeatureHistoryViewModel"/>；
    /// 这里保留滚动、窗口禁用与按钮事件桥接。
    /// </summary>
    public partial class FeatureHistoryDialog : LayerDialogBase
    {
        public FeatureHistoryDialog(Window owner, IMapLayerInfo layer, MainMapView arcMap, IDialogService dialogService, ILoggerAdapter logger, ISettingsService settings) : base(owner, layer, arcMap)
        {
            ViewModel = new FeatureHistoryViewModel(
                layer,
                dialogService,
                logger)
            {
                Settings = settings,
            };
            // DataContext 要在 InitializeComponent 之前设好：本窗口继承自 WindowBase，构造函数里已经把
            // DataContext 指到了窗口自身，晚设一步的话 XAML 里的 {Binding Settings.Xxx} 会先对着窗口求解一次
            DataContext = ViewModel;
            InitializeComponent();
            Title = "操作历史记录 - " + layer.Name;
            layer.Histories.CollectionChanged += Histories_CollectionChanged;
            arcMap.BoardTaskChanged += ArcMap_BoardTaskChanged;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public FeatureHistoryViewModel ViewModel { get; }

        /// <summary>
        /// 创建或打开图层对应的对话框。
        /// </summary>
        public static FeatureHistoryDialog Get(Window owner, IMapLayerInfo layer, MainMapView mapView, DialogFactory dialogFactory)
        {
            return GetInstance(layer, () => dialogFactory.Create<FeatureHistoryDialog>(owner, layer, mapView));
        }

        /// <summary>
        /// 关闭时退订：图层与主窗口都比本窗口活得久，不退订就会一直被事件链钉住（B7）
        /// </summary>
        protected override void OnClosed(EventArgs e)
        {
            base.OnClosed(e);
            Layer.Histories.CollectionChanged -= Histories_CollectionChanged;
            MapView.BoardTaskChanged -= ArcMap_BoardTaskChanged;
        }

        /// <summary>
        /// 仅在普通状态下可编辑
        /// </summary>
        private void ArcMap_BoardTaskChanged(object sender, BoardTaskChangedEventArgs e)
        {
            IsEnabled = e.NewTask == BoardTask.Ready;
        }

        /// <summary>
        /// 历史改变，自动移到最下
        /// </summary>
        private void Histories_CollectionChanged(object sender, System.Collections.Specialized.NotifyCollectionChangedEventArgs e)
        {
            scr.ScrollToEnd();
        }

        /// <summary>
        /// 单击撤销按钮
        /// </summary>
        private async void UndoButton_Click(object sender, RoutedEventArgs e)
        {
            if ((sender as Button)?.DataContext is not FeaturesChangedEventArgs current)
            {
                return;
            }
            IsEnabled = false;
            Owner.IsEnabled = false;
            try
            {
                await ViewModel.UndoAsync(current);
            }
            finally
            {
                IsEnabled = true;
                Owner.IsEnabled = true;
            }
        }

        /// <summary>
        /// 鼠标移到撤销按钮上，显示共撤销几步
        /// </summary>
        private void UndoButton_MouseEnter(object sender, MouseEventArgs e)
        {
            if ((sender as Button)?.DataContext is not FeaturesChangedEventArgs current)
            {
                return;
            }
            (sender as Button).ToolTip = $"撤销{ViewModel.GetUndoCount(current)}条操作";
        }
    }
}
