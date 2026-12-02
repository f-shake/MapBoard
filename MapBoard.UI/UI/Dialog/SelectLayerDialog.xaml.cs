using MapBoard.Mapping.Model;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System;
using System.Linq;
using System.Windows;
using System.Windows.Controls;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 选择图层对话框。候选筛选在 <see cref="SelectLayerViewModel"/>；
    /// 这里保留 Loaded 里的内容替换，因为那是纯控件操作。
    /// </summary>
    public partial class SelectLayerDialog : CommonDialog
    {
        public SelectLayerDialog(MapLayerCollection layers, Func<MapLayerInfo, bool> filter, bool excludeSelectedLayer)
        {
            ViewModel = new SelectLayerViewModel(layers, filter, excludeSelectedLayer)
            {
                Settings = AppServices.GetRequiredService<ISettingsService>(),
            };
            ViewModel.SelectedLayer = ViewModel.Layers.FirstOrDefault();
            InitializeComponent();
            DataContext = ViewModel;
        }

        /// <summary>
        /// 对话框的状态与校验。
        /// </summary>
        public SelectLayerViewModel ViewModel { get; }

        private void Window_Loaded(object sender, RoutedEventArgs e)
        {
            if (!ViewModel.HasSelectable)
            {
                Content = new TextBlock()
                {
                    Text = "没有可选择的图层",
                    VerticalAlignment = VerticalAlignment.Center,
                    HorizontalAlignment = HorizontalAlignment.Center
                };
            }
        }
    }
}
