using MapBoard.Mapping;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.ViewModels.Mobile;
using System.Threading.Tasks;

namespace MapBoard.Views;

public partial class ImportView : ContentView, ISidePanel
{
    public ImportView()
    {
        InitializeComponent();
    }

    public SwipeDirection Direction => SwipeDirection.Left;

    public int Length => 300;

    public bool Standalone => false;

    /// <summary>
    /// 地图控件。XAML 里声明的子视图不能构造注入，由 <see cref="MainPage"/> 创建后赋值。
    /// </summary>
    public MainMapView MapView { get; set; }

    private ImportViewModel ViewModel => BindingContext as ImportViewModel;

    public void OnPanelOpened()
    {
        // 面板打开时刷新地图包列表；接口方法本身是 void，所以用后台 Task 接住异常
        _ = RefreshFilesAsync();
    }

    /// <summary>
    /// 刷新地图包列表。枚举目录失败已在 ViewModel 里兜住，这里只防 ViewModel 还没接上的瞬间。
    /// </summary>
    private async Task RefreshFilesAsync()
    {
        ImportViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        await viewModel.LoadFilesAsync();
    }

    private async void ImportButton_Clicked(object sender, EventArgs e)
    {
        PickOptions options = new()
        {
            PickerTitle = "选取mbmpkg地图包文件",
            FileTypes = new FilePickerFileType(new Dictionary<DevicePlatform, IEnumerable<string>>()
            {
                [DevicePlatform.Android] = ["application/octet-stream"],
                [DevicePlatform.WinUI] = ["*.mbmpkg"]
            })
        };
        FileResult file = await FilePicker.Default.PickAsync(options);
        if (file != null)
        {
            await ImportAsync(file.FullPath);
        }
    }

    private async Task ImportAsync(string file)
    {
        ImportViewModel viewModel = ViewModel;
        if (viewModel == null)
        {
            return;
        }

        MainMapView mapView = MapView ?? throw new InvalidOperationException("地图包面板尚未注入地图视图");
        await viewModel.ImportAsync(file, mapView.Layers);
    }

    private async void FileCollection_SelectionChanged(object sender, SelectionChangedEventArgs e)
    {
        if (sender is not CollectionView collectionView || e.CurrentSelection.Count == 0)
        {
            return;
        }

        PackageFileInfo file = e.CurrentSelection[0] as PackageFileInfo;
        collectionView.SelectedItem = null;
        if (file == null)
        {
            return;
        }

        await ImportAsync(file.FullName);
    }
}
