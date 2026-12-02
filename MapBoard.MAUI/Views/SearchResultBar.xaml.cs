using Esri.ArcGISRuntime.Geometry;
using Esri.ArcGISRuntime.UI.Editing;
using MapBoard.Mapping;
using MapBoard.Models;
using MapBoard.Util;
using MapBoard.ViewModels;
using MapBoard.Views.Dialogs;
using System.Threading.Tasks;

namespace MapBoard.Views;

public partial class SearchResultBar : ContentView, ISidePanel
{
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
        MainMapView.Current.SearchOverlay.Hide();
    }

    private void ContentView_Loaded(object sender, EventArgs e)
    {
    }

    private async void ViewTableButton_Click(object sender, EventArgs e)
    {
        var overlay = MainMapView.Current.SearchOverlay;
        await AttributeTableView.ShowAsync(overlay.CurrentLayer, overlay.CurrentFeatures);
    }
}