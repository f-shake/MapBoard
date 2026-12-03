namespace MapBoard.Views;

public partial class TrackingBar : ContentView, ISidePanel
{
    public TrackingBar()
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
}
