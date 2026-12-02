using Esri.ArcGISRuntime.Data;
using MapBoard.Mapping;
using MapBoard.UI.Bar;
using System.Collections.ObjectModel;
using System.Windows;
using System.Windows.Media;
using System;
using System.Diagnostics;
using System.Threading.Tasks;
using System.Windows.Documents;
using System.Collections.Generic;
using System.Linq;
using MapBoard.Mapping.Model;
using System.Runtime.CompilerServices;
using System.IO;
using System.Windows.Input;
using MapBoard.Util;
using System.ComponentModel;
using MapBoard.IO.Formats;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 显示缩略图对话框
    /// </summary>
    public partial class ShowImageDialog : RightBottomFloatDialogBase
    {
        /// <summary>
        /// 可能需要转换才能显示的文件类型
        /// </summary>
        public static readonly string[] needConvertExtensions = new string[] { ".heif", ".heic", ".avif" };

        /// <summary>
        /// 已经经过转换的源文件和转换后文件的映射
        /// </summary>
        private static Dictionary<string, string> convertedImages = new Dictionary<string, string>();

        /// <summary>
        /// 上次没删掉的临时文件，下次换图/关闭时重试（D45）。
        /// </summary>
        private static readonly List<string> pendingDeletes = new List<string>();

        /// <summary>
        /// 本窗口为单例模式，以保证窗口大小和位置不变
        /// </summary>
        private static ShowImageDialog instance = null;

        /// <summary>
        /// 当前显示的图片的路径
        /// </summary>
        private string currentImagePath;

        /// <summary>
        /// 一个用于记录当前加载的图片是否为最后一张选择的图片的版本值
        /// </summary>
        private volatile int version = 0;

        private ShowImageDialog(Window owner, MainMapView mapView) : base(owner)
        {
            WindowStartupLocation = WindowStartupLocation.Manual;
            InitializeComponent();
            PropertyChanged += ShowImageDialog_PropertyChanged;
            mapView.BoardTaskChanged += MapView_BoardTaskChanged;
        }

        /// <summary>
        /// 图片URI
        /// </summary>
        public Uri ImageUri { get; set; }

        /// <summary>
        /// 是否正在加载
        /// </summary>
        public bool Loading { get; set; }

        /// <summary>
        /// 垂直偏移
        /// </summary>
        protected override int OffsetY => 248;

        /// <summary>
        /// 显示窗口，如果还未创建则先创建
        /// </summary>
        /// <param name="owner"></param>
        /// <param name="mapView"></param>
        /// <returns></returns>
        public static ShowImageDialog CreateAndShow(Window owner, MainMapView mapView)
        {
            if (instance == null)
            {
                instance = new ShowImageDialog(owner, mapView);
                owner.Closing += (s, e) => instance = null;
            }
            instance.Show();
            return instance;
        }

        /// <summary>
        /// 设置图像路径
        /// </summary>
        /// <param name="imagePath"></param>
        /// <returns></returns>
        public async Task SetImageAsync(string imagePath)
        {
            // D45：换图前重试上次没删掉的临时文件（隐藏时正在显示的那张可能还占着句柄）
            RetryPendingDeletes();
            currentImagePath = imagePath;
            ImageUri = null;
            if (imagePath == null)
            {
                return;
            }
            Loading = true;

            version++;
            int currentVersion = version;
            try
            {
                if (Config.Instance.ThumbnailCompatibilityMode
                    && needConvertExtensions.Contains(Path.GetExtension(imagePath).ToLower()))
                {
                    string convertedImagePath = null;
                    //查询缓存
                    if (convertedImages.ContainsKey(imagePath) && File.Exists(convertedImages[imagePath]))
                    {
                        convertedImagePath = convertedImages[imagePath];
                    }
                    else
                    {
                        PresentationSource source = PresentationSource.FromVisual(this);
                        convertedImagePath = await Photo.GetDisplayableImage(imagePath,
                           (uint)Math.Max(ActualHeight * source.CompositionTarget.TransformToDevice.M22,
                           ActualWidth * source.CompositionTarget.TransformToDevice.M11));
                        convertedImages.Add(imagePath, convertedImagePath);
                    }

                    //由于转换时间比较长，如果在转换时又选择了另一张图片，就会导致问题，所以需要保证没有选择新的图片
                    if (currentVersion == version)
                    {
                        ImageUri = new Uri(convertedImagePath);
                    }
                }
                else
                {
                    ImageUri = new Uri(imagePath);
                }
            }
            catch (Exception ex)
            {
                Debug.WriteLine($"无法加载{imagePath}：{ex.Message}");
            }
            finally
            {
                if (currentVersion == version)
                {
                    Loading = false;
                }
            }
        }

        /// <summary>
        /// 鼠标双击打开图片
        /// </summary>
        /// <param name="e"></param>
        protected override void OnMouseDoubleClick(MouseButtonEventArgs e)
        {
            base.OnPreviewMouseDoubleClick(e);
            if (currentImagePath != null)
            {
                IOUtility.TryOpenInShellAsync(currentImagePath);
            }
        }

        /// <summary>
        /// 渲染完成，重置缩放
        /// </summary>
        /// <param name="sizeInfo"></param>
        protected override void OnRenderSizeChanged(SizeChangedInfo sizeInfo)
        {
            base.OnRenderSizeChanged(sizeInfo);
            zb.Reset();
        }

        /// <summary>
        /// 如果不在选择状态，则隐藏窗口
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void MapView_BoardTaskChanged(object sender, BoardTaskChangedEventArgs e)
        {
            if (e.NewTask is not BoardTask.Select && Visibility == Visibility.Visible)
            {
                Hide();
                // D45：隐藏即清掉缩略图转换产生的临时文件，否则每看一张 HEIF 就在 %TEMP% 留一份
                ClearConvertedImages();
            }
        }

        /// <summary>
        /// 窗口关闭时清理临时文件。
        /// </summary>
        /// <remarks>
        /// 关窗时正在显示的那一张可能还被 WPF 占着句柄，删不掉就留给系统临时目录（进程退出后由系统回收）。
        /// 这里不紧跟一次重试：同一个调用栈里重试必然再失败，为一个临时文件强行 `GC.Collect()` 也不值得。
        /// 下次换图时会重试（`SetImageAsync` 开头）。
        /// </remarks>
        protected override void OnClosed(EventArgs e)
        {
            ClearConvertedImages();
            base.OnClosed(e);
        }

        /// <summary>
        /// 删掉本窗口创建的所有临时转换文件（D45）。
        /// </summary>
        /// <remarks>
        /// 删之前必须先断开 <see cref="ImageUri"/>：正在显示的那张图的 `BitmapImage` 可能还占着文件句柄，
        /// 直接删会抛 IOException 被吞掉，于是“每次隐藏漏一张”，等于没清理。
        /// 删不掉的记进 <see cref="pendingDeletes"/>，下次换图或关闭时再试。
        /// </remarks>
        private void ClearConvertedImages()
        {
            ImageUri = null;
            foreach (string tempPath in convertedImages.Values)
            {
                // 删不掉就排队，等下次换图或关闭时再试（这里不再立刻重试同一个文件，那次必然也失败）
                if (!TryDeleteTempFile(tempPath))
                {
                    pendingDeletes.Add(tempPath);
                }
            }
            convertedImages.Clear();
        }

        /// <summary>
        /// 重试上次没删掉的临时文件（D45）。
        /// </summary>
        private static void RetryPendingDeletes()
        {
            foreach (string tempPath in pendingDeletes.ToArray())
            {
                if (TryDeleteTempFile(tempPath))
                {
                    pendingDeletes.Remove(tempPath);
                }
            }
        }

        /// <summary>
        /// 删除一个临时文件，返回是否已经不存在。
        /// </summary>
        private static bool TryDeleteTempFile(string path)
        {
            try
            {
                if (File.Exists(path))
                {
                    File.Delete(path);
                }
                return true;
            }
            catch (Exception ex)
            {
                App.Log?.Error($"临时预览文件删除失败：{path}", ex);
                return false;
            }
        }
        /// <summary>
        /// 图片改变，重置缩放
        /// </summary>
        /// <param name="sender"></param>
        /// <param name="e"></param>
        private void ShowImageDialog_PropertyChanged(object sender, System.ComponentModel.PropertyChangedEventArgs e)
        {
            if (e.PropertyName == nameof(ImageUri))
            {
                zb.Reset();
            }
        }
    }
}

