using CommunityToolkit.Maui.Extensions;
using CommunityToolkit.Maui.Views;
using MapBoard.ViewModels;

namespace MapBoard.Views;

public partial class ProgressPopup : Popup
{
    private bool closeRequested;

    public ProgressPopup(string message)
    {
        var viewModel = new ProgressPopupViewModel()
        {
            Message = message
        };
        BindingContext = viewModel;
        InitializeComponent();

        // ShowPopupAsync 是即发即忘，调用方可能在弹窗真正进入模态栈之前就 Close()。
        // 那时 CloseAsync 会抛“未找到”，如果不补这一手，弹窗随后照样会盖上来且没人再关它。
        Opened += (_, _) =>
        {
            if (closeRequested)
            {
                this.TryClose();
            }
        };
    }

    public static ProgressPopup Show(string message)
    {
        var popup = new ProgressPopup(message);
        // 这里不等待：调用方拿到句柄就去干活，关闭由 Close() 负责
        _ = MainPage.Current.ShowPopupAsync(popup);
        return popup;
    }

    public void Close()
    {
        closeRequested = true;
        this.TryClose();
    }
}