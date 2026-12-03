using MapBoard.Mapping;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.UI.Services;
using MapBoard.Util;
using System;
using System.ComponentModel;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 显示缩略图对话框。转换缓存与临时文件清理在 <see cref="ShowImageViewModel"/>；
    /// 这里保留窗口单例、DPI 尺寸换算、缩放重置与双击打开文件。
    /// </summary>
    public partial class ShowImageDialog : RightBottomFloatDialogBase
    {
        /// <summary>
        /// 本窗口为单例模式，以保证窗口大小和位置不变
        /// </summary>
        private static ShowImageDialog instance;

        private readonly MainMapView mapView;

        public ShowImageDialog(Window owner, MainMapView mapView, ISettingsService settings, ILoggerAdapter logger) : base(owner)
        {
            this.mapView = mapView;
            ViewModel = new ShowImageViewModel(
                settings,
                logger);
            WindowStartupLocation = WindowStartupLocation.Manual;
            InitializeComponent();
            DataContext = ViewModel;
            ViewModel.PropertyChanged += ViewModel_PropertyChanged;
            mapView.BoardTaskChanged += MapView_BoardTaskChanged;
        }

        /// <summary>
        /// 对话框的状态。
        /// </summary>
        public ShowImageViewModel ViewModel { get; }

        /// <summary>
        /// 垂直偏移
        /// </summary>
        protected override int OffsetY => 248;

        /// <summary>
        /// 显示窗口，如果还未创建则先创建
        /// </summary>
        public static ShowImageDialog CreateAndShow(Window owner, MainMapView mapView, DialogFactory dialogFactory)
        {
            if (instance == null)
            {
                instance = dialogFactory.Create<ShowImageDialog>(owner, mapView);
                owner.Closing += Owner_Closing;
            }
            instance.Show();
            return instance;
        }

        /// <summary>
        /// 宿主关闭时清掉单例，并退订（N3：原来的匿名 lambda 每次重开都会再挂一个）。
        /// </summary>
        private static void Owner_Closing(object sender, CancelEventArgs e)
        {
            if (sender is Window window)
            {
                window.Closing -= Owner_Closing;
            }
            instance = null;
        }

        /// <summary>
        /// 设置图像路径。
        /// </summary>
        public async Task SetImageAsync(string imagePath)
        {
            PresentationSource source = PresentationSource.FromVisual(this);
            double m11 = source?.CompositionTarget?.TransformToDevice.M11 ?? 1;
            double m22 = source?.CompositionTarget?.TransformToDevice.M22 ?? 1;
            await ViewModel.SetImageAsync(imagePath, ActualWidth * m11, ActualHeight * m22);
        }

        /// <summary>
        /// 鼠标双击打开图片
        /// </summary>
        protected override void OnMouseDoubleClick(MouseButtonEventArgs e)
        {
            base.OnPreviewMouseDoubleClick(e);
            if (ViewModel.CurrentImagePath != null)
            {
                _ = IOUtility.TryOpenInShellAsync(ViewModel.CurrentImagePath);
            }
        }

        /// <summary>
        /// 渲染完成，重置缩放
        /// </summary>
        protected override void OnRenderSizeChanged(SizeChangedInfo sizeInfo)
        {
            base.OnRenderSizeChanged(sizeInfo);
            zb.Reset();
        }

        /// <summary>
        /// 如果不在选择状态，则隐藏窗口
        /// </summary>
        private void MapView_BoardTaskChanged(object sender, BoardTaskChangedEventArgs e)
        {
            if (e.NewTask is not BoardTask.Select && Visibility == Visibility.Visible)
            {
                Hide();
                // D45：隐藏即清掉缩略图转换产生的临时文件，否则每看一张 HEIF 就在 %TEMP% 留一份
                ViewModel.ClearConvertedImages();
            }
        }

        /// <summary>
        /// 窗口关闭时清理临时文件并退订。
        /// </summary>
        protected override void OnClosed(EventArgs e)
        {
            ViewModel.ClearConvertedImages();
            ViewModel.PropertyChanged -= ViewModel_PropertyChanged;
            if (Owner != null)
            {
                Owner.Closing -= Owner_Closing;
            }
            mapView.BoardTaskChanged -= MapView_BoardTaskChanged;
            instance = null;
            base.OnClosed(e);
        }

        /// <summary>
        /// 图片改变，重置缩放
        /// </summary>
        private void ViewModel_PropertyChanged(object sender, PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(ViewModel.ImageUri))
            {
                zb.Reset();
            }
        }
    }
}
