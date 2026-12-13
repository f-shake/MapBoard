using FzLib.Programming;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.ViewModels.Bars;
using MapBoard.UI.Services;
using MapBoard.Util;
using MapBoard.Wpf;
using MapBoard.Wpf.Dialog;
using System;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Input;

namespace MapBoard.UI.Bar
{
    /// <summary>
    /// 属性面板。展示内容与展开条件在 <see cref="AttributesBarViewModel"/>；
    /// 这里保留 DataGrid 的编辑焦点、Ctrl+Enter 提交、复制/打开值这些控件动作。
    /// </summary>
    public partial class AttributesBar : BarBase
    {
        /// <summary>
        /// 当前展开宽度。默认比原来宽一些，长属性值不用每行断成好几截；用户可以拖左边缘调整。
        /// </summary>
        private double expandedWidth = 340;

        public AttributesBar()
        {
            InitializeComponent();
            Width = expandedWidth;
        }

        /// <summary>
        /// 条的状态。
        /// </summary>
        public AttributesBarViewModel ViewModel { get; private set; }

        /// <summary>
        /// 展开的宽度
        /// </summary>
        public override double ExpandDistance => expandedWidth;

        /// <summary>
        /// 拖左边缘调整宽度。
        /// </summary>
        private void ResizeThumb_DragDelta(object sender, System.Windows.Controls.Primitives.DragDeltaEventArgs e)
        {
            double width = System.Math.Max(200, System.Math.Min(expandedWidth - e.HorizontalChange, 900));
            if (double.IsNaN(width) || double.IsInfinity(width))
            {
                return;
            }
            expandedWidth = width;
            Width = width;
        }

        /// <summary>
        /// 展开方向
        /// </summary>
        protected override ExpandDirection ExpandDirection => ExpandDirection.Left;

        /// <summary>
        /// 初始化
        /// </summary>
        public override void Initialize()
        {
            ViewModel = new AttributesBarViewModel(MapView.Interaction);
            DataContext = ViewModel;
            ViewModel.OpenStateChanged += ViewModel_OpenStateChanged;
            MapView.Interaction.StateChanged += Interaction_StateChanged;
        }

        private void ViewModel_OpenStateChanged(object sender, EventArgs e)
        {
            if (ViewModel.ShouldBeOpen)
            {
                Expand();
            }
            else
            {
                Collapse();
            }
        }

        private void Interaction_StateChanged(object sender, InteractionStateChangedEventArgs e)
        {
            ViewModel.Refresh(e);
            if (ViewModel.ShouldBeOpen)
            {
                // 绘制中属性值可编辑；选择态只读（原 ExpandOrCollapse 里的两处赋值）
                dataGrid.Columns[1].IsReadOnly = e.Task != BoardTask.Draw;
            }
        }

        /// <summary>
        /// 按下Ctrl+回车，保存
        /// </summary>
        private void DataGrid_PreviewKeyDown(object sender, KeyEventArgs e)
        {
            if (e.Key == Key.Enter && Keyboard.Modifiers == ModifierKeys.Control)
            {
                // 让编辑控件失去焦点以更新绑定数据源
                (sender as FrameworkElement).Focus();
                var bindings = BindingOperations.GetSourceUpdatingBindingGroups(sender as DataGrid);
                foreach (BindingGroup binding in bindings)
                {
                    binding.UpdateSources();
                }
                ViewModel.StopAndSave();
            }
        }

        /// <summary>
        /// 单元格被选择，直接开始编辑
        /// </summary>
        private void DataGridCell_Selected(object sender, RoutedEventArgs e)
        {
            if (e.OriginalSource.GetType() == typeof(DataGridCell) && MapView.Interaction.CurrentTask == BoardTask.Draw)
            {
                DataGrid grd = (DataGrid)sender;
                grd.BeginEdit(e);
                // 找到 DataGridCell 中第一个（唯一一个）TextBox
                TextBox txt = (e.OriginalSource as FrameworkElement).GetChild<TextBox>();
                if (txt != null)
                {
                    // 让 TextBox 获取焦点和键盘焦点
                    txt.Focus();
                    Keyboard.Focus(txt);
                }
            }
        }

        /// <summary>
        /// 鼠标左键按下，如果是文件或目录，那么打开文件或目录。然后放入剪贴板
        /// </summary>
        private async void TextBlock_PreviewMouseLeftButtonDown(object sender, MouseButtonEventArgs e)
        {
            if (!dataGrid.Columns[1].IsReadOnly)
            {
                return;
            }
            string text = (sender as TextBlock).Text;
            if (string.IsNullOrEmpty(text))
            {
                return;
            }
            if (File.Exists(text)
                || Directory.Exists(text)
                || Uri.TryCreate(text, UriKind.Absolute, out Uri uriResult)
                && (uriResult.Scheme == Uri.UriSchemeHttp || uriResult.Scheme == Uri.UriSchemeHttps))
            {
                await IOUtility.TryOpenInShellAsync(text);
            }
            try
            {
                Clipboard.SetText(text);
                SnakeBar.Show(this.GetWindow(), $"已复制{text}到剪贴板");
            }
            catch (Exception ex)
            {
                SnakeBar.ShowError(this.GetWindow(), ex.Message);
            }
        }
    }
}
