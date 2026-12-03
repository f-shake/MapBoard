using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.UI.Editing;
using MapBoard.Mapping;
using MapBoard.Util;
using MapBoard.Views.Dialogs;
using System.Threading.Tasks;

namespace MapBoard.Views;

public partial class SearchResultBar : ContentView, ISidePanel
{
    /// <summary>
    /// 地图控件，由主页面注入。搜索结果叠加层属于地图控件内部，因此仍留在视图里操作。
    /// </summary>
    public MainMapView MapView { get; set; }

    public SearchResultBar()
    {
        InitializeComponent();
    }

    public SwipeDirection Direction => SwipeDirection.Up;

    public int Length => 0;

    public bool Standalone => true;

    public void OnPanelClosed()
    {
    }

    public void OnPanelOpening()
    {
    }

    private void CancelSearchResultButton_Click(object sender, EventArgs e)
    {
        MapView.SearchOverlay.Hide();
    }

    private void ContentView_Loaded(object sender, EventArgs e)
    {
    }

    private async void ViewTableButton_Click(object sender, EventArgs e)
    {
        var overlay = MapView.SearchOverlay;
        await AttributeTableView.ShowAsync(overlay.CurrentLayer, overlay.CurrentFeatures);
    }
}