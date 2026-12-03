using MapBoard.IO;
using MapBoard.Presentation.ViewModels.Mobile;
using MapBoard.Services;
using System;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Threading.Tasks;

namespace MapBoard.Views;

public partial class FtpView : ContentView, ISidePanel
{
    private FtpService ftpService;

    /// <summary>
    /// 目录集合。XAML 实例化的子视图由宿主 <c>MainPage</c> 在初始化时赋值（B11 起的既有做法）。
    /// </summary>
    public IFolderPaths StoragePaths { get; set; }

    public FtpView()
    {
        InitializeComponent();
#if WINDOWS
        btnFtp.IsVisible = false;
        btnOpenDir.IsVisible = true;
        grdFtpInfo.IsVisible = false;
#endif

#if !ANDROID
        lblSaveGpx.IsVisible = false;
#endif
    }

    public SwipeDirection Direction => SwipeDirection.Left;

    public int Length => 300;

    public bool Standalone => false;

    private FtpViewModel ViewModel => BindingContext as FtpViewModel;

    public void OnPanelOpened()
    {
        // 地址属于平台信息（网卡/热点切换后会变），所以每次打开都重新取一次交给 ViewModel 显示
        ViewModel?.SetIpAddresses(FtpService.GetIpAddress());
    }

    private string GetSelectedDir()
    {
        string dir = null;
        if (rbtnDataDir.IsChecked)
        {
            dir = StoragePaths.DataPath;
        }
        else if (rbtnLogDir.IsChecked)
        {
            dir = StoragePaths.LogsPath;
        }
        else if (rbtnTrackDir.IsChecked)
        {
            dir = StoragePaths.TrackPath;
        }
        else if (rbtnRootDir.IsChecked)
        {
            dir = FileSystem.AppDataDirectory;
        }
        else if (rbtnCacheDir.IsChecked)
        {
            dir = FileSystem.CacheDirectory;
        }
        else if (rbtnPackageDir.IsChecked)
        {
            dir = StoragePaths.PackagePath;
        }

        return dir;
    }

    private void OpenDirButton_Clicked(object sender, EventArgs e)
    {
#if WINDOWS
        string dir = GetSelectedDir();
        Process.Start("explorer.exe", dir);
#else
        throw new NotSupportedException();
#endif
    }

    private async void StartStopFtpButton_Clicked(object sender, EventArgs e)
    {
        FtpViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        // FTP 服务器本身是平台服务，生命周期留在视图；ViewModel 只决定“现在该开还是该关”和文案
        await viewModel.ToggleAsync(StartFtpAsync, StopFtpAsync);
    }

    private async Task StartFtpAsync()
    {
        string dir = GetSelectedDir();
        ftpService = new FtpService(dir);
        try
        {
            await ftpService.StartServerAsync();
        }
        catch
        {
            // 启动失败时不能留下一个“看起来开着”的服务对象，否则下一次点击会走停止分支
            ftpService = null;
            throw;
        }
    }

    private async Task StopFtpAsync()
    {
        if (ftpService == null)
        {
            return;
        }

        await ftpService.StopServerAsync();
        ftpService = null;
    }

    private async void SaveTracksToDownloads_Tapped(object sender, TappedEventArgs e)
    {
#if ANDROID
        FtpViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        await viewModel.SaveTracksToDownloadsAsync(SaveTracksToDownloadsAsync);
#else
        await Task.CompletedTask;
#endif
    }

#if ANDROID
    /// <summary>
    /// 把轨迹目录里的 GPX 复制到系统下载目录，返回目标目录用于提示。
    /// </summary>
    private async Task<string> SaveTracksToDownloadsAsync()
    {
        var root = Android.OS.Environment.GetExternalStoragePublicDirectory(Android.OS.Environment.DirectoryDownloads);
        root = new Java.IO.File(root, AppInfo.Name);
        root.Mkdir();

        await Task.Run(() =>
        {
            var gpxFiles = Directory.EnumerateFiles(StoragePaths.TrackPath, "*.gpx").ToList();
            foreach (string name in gpxFiles)
            {
                string dist = Path.Combine(root.Path, Path.GetFileName(name));
                File.Copy(name, dist, true);
                File.SetLastWriteTime(dist, File.GetLastWriteTime(name));
            }
        });

        return root.Path;
    }
#endif
}
