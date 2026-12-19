using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Services;
using MapBoard.UI.Services;
using MapBoard.Wpf.CommonDialog;
using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Input;
using iNKORE.UI.WPF.Modern.Controls;

namespace MapBoard.UI.Dialog
{
    /// <summary>
    /// 图层样式设置对话框。内容复用 <see cref="LayerSettingPanel"/>，
    /// 从图层右键菜单“样式设置”打开。
    /// </summary>
    /// <remarks>
    /// CommonDialog 的静态队列会等待当前 ContentDialog 关闭后才弹下一个，
    /// 所以样式设置内部的输入框和错误提示改用本对话框内容区上的内联提示。
    /// </remarks>
    public partial class LayerStyleDialog : CommonDialog
    {
        private TaskCompletionSource<string> inlineInputCompletion;

        private TaskCompletionSource<bool> inlineMessageCompletion;

        public LayerStyleDialog(MainMapView mapView, IMapLayerInfo layer, MapViewPanelServices services)
        {
            MapView = mapView ?? throw new ArgumentNullException(nameof(mapView));
            Layer = layer ?? throw new ArgumentNullException(nameof(layer));
            _ = services ?? throw new ArgumentNullException(nameof(services));
            InitializeComponent();
            Title = $"样式设置 - {layer.Name}";
            if (!ReferenceEquals(mapView.Layers.Selected, layer))
            {
                mapView.Layers.Selected = layer;
            }
            layerSettings.Initialize(mapView, services, new InlineDialogService(this, services.Dialogs));
            Closed += (s, e) =>
            {
                CloseInlineDialog(null);
                layerSettings.Teardown();
            };
        }

        /// <summary>
        /// 地图。
        /// </summary>
        public MainMapView MapView { get; }

        /// <summary>
        /// 正在设置样式的图层。
        /// </summary>
        public IMapLayerInfo Layer { get; }

        private async void CommonDialog_PrimaryButtonClick(ContentDialog sender, ContentDialogButtonClickEventArgs args)
        {
            // 应用后保持对话框打开，和原来的“应用样式”一样可以继续调整；关闭按钮才关闭。
            args.Cancel = true;
            if (inlineDialog.Visibility == Visibility.Visible)
            {
                return;
            }
            try
            {
                await layerSettings.SaveStyles();
                MapView.Layers.Save();
            }
            catch (Exception ex)
            {
                await ShowInlineMessageAsync("保存样式失败", ex.Message, ex.ToString());
            }
        }

        private Task ShowInlineMessageAsync(string title, string message, string detail)
        {
            inlineDialogTitle.Text = title ?? string.Empty;
            inlineDialogMessage.Text = message ?? string.Empty;
            inlineDialogMessage.Visibility = string.IsNullOrEmpty(message) ? Visibility.Collapsed : Visibility.Visible;
            inlineDialogDetail.Text = detail ?? string.Empty;
            inlineDialogDetailView.Visibility = string.IsNullOrEmpty(detail) ? Visibility.Collapsed : Visibility.Visible;
            inlineDialogInput.Visibility = Visibility.Collapsed;
            inlineDialogCancelButton.Visibility = Visibility.Collapsed;

            TaskCompletionSource<bool> completion = new TaskCompletionSource<bool>();
            inlineMessageCompletion = completion;
            inlineDialog.Visibility = Visibility.Visible;
            inlineDialogOkButton.Focus();
            return completion.Task;
        }

        private Task<string> ShowInlineInputAsync(string title, string defaultText)
        {
            inlineDialogTitle.Text = title ?? string.Empty;
            inlineDialogMessage.Visibility = Visibility.Collapsed;
            inlineDialogDetailView.Visibility = Visibility.Collapsed;
            inlineDialogInput.Text = defaultText ?? string.Empty;
            inlineDialogInput.Visibility = Visibility.Visible;
            inlineDialogCancelButton.Visibility = Visibility.Visible;

            TaskCompletionSource<string> completion = new TaskCompletionSource<string>();
            inlineInputCompletion = completion;
            inlineDialog.Visibility = Visibility.Visible;
            inlineDialogInput.Focus();
            Keyboard.Focus(inlineDialogInput);
            inlineDialogInput.SelectAll();
            return completion.Task;
        }

        private void CloseInlineDialog(string inputResult)
        {
            inlineDialog.Visibility = Visibility.Collapsed;
            inlineDialogInput.Text = string.Empty;
            TaskCompletionSource<string> input = inlineInputCompletion;
            inlineInputCompletion = null;
            TaskCompletionSource<bool> message = inlineMessageCompletion;
            inlineMessageCompletion = null;
            input?.TrySetResult(inputResult);
            message?.TrySetResult(true);
        }

        private void InlineDialogOkButton_Click(object sender, RoutedEventArgs e)
        {
            CloseInlineDialog(inlineDialogInput.Visibility == Visibility.Visible ? inlineDialogInput.Text : null);
        }

        private void InlineDialogCancelButton_Click(object sender, RoutedEventArgs e)
        {
            CloseInlineDialog(null);
        }

        private void LayerStyleDialog_PreviewKeyDown(object sender, KeyEventArgs e)
        {
            if (inlineDialog.Visibility != Visibility.Visible)
            {
                return;
            }
            if (e.Key == Key.Escape)
            {
                CloseInlineDialog(null);
                e.Handled = true;
            }
            else if (e.Key == Key.Enter && inlineDialogInput.Visibility == Visibility.Visible)
            {
                CloseInlineDialog(inlineDialogInput.Text);
                e.Handled = true;
            }
        }

        /// <summary>
        /// 样式设置 ContentDialog 打开期间使用的弹窗服务：输入与错误提示走对话框内的覆盖层，
        /// 其余不在这里出现的弹窗仍交给原来的服务。
        /// </summary>
        private sealed class InlineDialogService : IDialogService
        {
            private readonly LayerStyleDialog owner;

            private readonly IDialogService fallback;

            public InlineDialogService(LayerStyleDialog owner, IDialogService fallback)
            {
                this.owner = owner;
                this.fallback = fallback;
            }

            public Task ShowInfoAsync(string title, string message = null)
            {
                return owner.ShowInlineMessageAsync(title, message, null);
            }

            public Task ShowErrorAsync(Exception exception, string message = null)
            {
                if (exception == null)
                {
                    return owner.ShowInlineMessageAsync("错误", message, null);
                }
                return owner.ShowInlineMessageAsync(message ?? "错误", exception.Message, exception.ToString());
            }

            public Task ShowErrorAsync(string message, string detail = null, string title = "错误")
            {
                return owner.ShowInlineMessageAsync(title, message, detail);
            }

            public Task<string> ShowInputAsync(string title, string defaultText = "", bool multiLines = false, int maxLines = 1)
            {
                return owner.ShowInlineInputAsync(title, defaultText);
            }

            public Task<bool> ShowYesNoAsync(string title, string message = null, string detail = null)
            {
                return fallback.ShowYesNoAsync(title, message, detail);
            }

            public Task<int?> ShowIntInputAsync(string title, int? defaultValue = null)
            {
                return fallback.ShowIntInputAsync(title, defaultValue);
            }

            public Task<double?> ShowDoubleInputAsync(string title, double? defaultValue = null)
            {
                return fallback.ShowDoubleInputAsync(title, defaultValue);
            }

            public Task<int> ShowSelectItemAsync(string title, IEnumerable<SelectItemOption> items, string extraButtonText = null,
                Action extraButtonAction = null)
            {
                return fallback.ShowSelectItemAsync(title, items, extraButtonText, extraButtonAction);
            }

            public Task<IReadOnlyList<CheckItemOption>> ShowCheckBoxAsync(string title, IEnumerable<CheckItemOption> items,
                bool needAtLeastOneCheck = false, string extraButtonText = null, Action extraButtonAction = null)
            {
                return fallback.ShowCheckBoxAsync(title, items, needAtLeastOneCheck, extraButtonText, extraButtonAction);
            }

            public Task ShowErrorsAsync(string title, ICollection<ItemsOperationError> errors)
            {
                return fallback.ShowErrorsAsync(title, errors);
            }

            public Task<int> ShowActionSheetAsync(string title, IReadOnlyList<string> options, string cancelText = "取消")
            {
                return fallback.ShowActionSheetAsync(title, options, cancelText);
            }

            public Task<string> ShowQuerySqlBuilderAsync(IMapLayerInfo layer)
            {
                return fallback.ShowQuerySqlBuilderAsync(layer);
            }
        }
    }
}
