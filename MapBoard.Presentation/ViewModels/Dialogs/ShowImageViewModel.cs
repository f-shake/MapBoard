using MapBoard.IO.Formats;
using MapBoard.Presentation.Services;
using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Presentation.ViewModels.Dialogs
{
    /// <summary>
    /// 显示缩略图。转换缓存、临时文件清理与版本号防竞态在这里；
    /// 像素尺寸由 View 传入（它才知道窗口的实际大小与 DPI）。
    /// </summary>
    public class ShowImageViewModel : ViewModelBase
    {
        /// <summary>
        /// 可能需要转换才能显示的文件类型。
        /// </summary>
        private static readonly string[] NeedConvertExtensions = new string[] { ".heif", ".heic", ".avif" };

        private readonly ISettingsService settings;
        private readonly ILoggerAdapter logger;
        private readonly Dictionary<string, string> convertedImages = new Dictionary<string, string>();
        private readonly List<string> pendingDeletes = new List<string>();

        private Uri imageUri;
        private bool loading;
        private volatile int version;

        public ShowImageViewModel(ISettingsService settings, ILoggerAdapter logger)
        {
            this.settings = settings ?? throw new ArgumentNullException(nameof(settings));
            this.logger = logger;
        }

        /// <summary>
        /// 图片 URI。
        /// </summary>
        public Uri ImageUri
        {
            get => imageUri;
            private set => SetProperty(ref imageUri, value);
        }

        /// <summary>
        /// 是否正在加载。
        /// </summary>
        public bool Loading
        {
            get => loading;
            private set => SetProperty(ref loading, value);
        }

        /// <summary>
        /// 当前显示的图片路径。
        /// </summary>
        public string CurrentImagePath { get; private set; }

        /// <summary>
        /// 设置要显示的图片。
        /// </summary>
        /// <param name="imagePath">图片路径。</param>
        /// <param name="pixelWidth">显示区域的像素宽。</param>
        /// <param name="pixelHeight">显示区域的像素高。</param>
        public async Task SetImageAsync(string imagePath, double pixelWidth, double pixelHeight)
        {
            // D45：换图前重试上次没删掉的临时文件（隐藏时正在显示的那张可能还占着句柄）
            RetryPendingDeletes();
            CurrentImagePath = imagePath;
            ImageUri = null;
            if (imagePath == null)
            {
                return;
            }
            Loading = true;

            int currentVersion = ++version;
            try
            {
                if (settings.ThumbnailCompatibilityMode
                    && NeedConvertExtensions.Contains(Path.GetExtension(imagePath).ToLowerInvariant()))
                {
                    string convertedImagePath;
                    if (convertedImages.TryGetValue(imagePath, out string cached) && File.Exists(cached))
                    {
                        convertedImagePath = cached;
                    }
                    else
                    {
                        convertedImagePath = await Photo.GetDisplayableImage(imagePath, (uint)Math.Max(pixelWidth, pixelHeight));
                        convertedImages[imagePath] = convertedImagePath;
                    }

                    // 转换可能很慢，期间用户可能又选了另一张图，所以只在版本没变时提交结果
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
                logger?.Info($"无法加载{imagePath}：{ex.Message}");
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
        /// 删掉本窗口创建的所有临时转换文件（D45）。
        /// </summary>
        public void ClearConvertedImages()
        {
            // 删之前必须先断开 ImageUri：正在显示的那张图的 BitmapImage 可能还占着文件句柄
            ImageUri = null;
            foreach (string tempPath in convertedImages.Values.ToList())
            {
                if (!TryDeleteTempFile(tempPath))
                {
                    pendingDeletes.Add(tempPath);
                }
            }
            convertedImages.Clear();
        }

        /// <inheritdoc />
        public override bool Validate() => true;

        private void RetryPendingDeletes()
        {
            foreach (string tempPath in pendingDeletes.ToArray())
            {
                if (TryDeleteTempFile(tempPath))
                {
                    pendingDeletes.Remove(tempPath);
                }
            }
        }

        private bool TryDeleteTempFile(string path)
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
                logger?.Error($"临时预览文件删除失败：{path}", ex);
                return false;
            }
        }
    }
}
