using CommunityToolkit.Maui;
using CommunityToolkit.Maui.Core;
using CommunityToolkit.Maui.Extensions;
using CommunityToolkit.Maui.Views;
using MapBoard.Diagnostics;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.Services;
using MapBoard.Presentation.Util;
using MapBoard.Views;
using Microsoft.Maui.Controls.Shapes;
using System;
using System.Threading.Tasks;

namespace MapBoard.Services
{
    /// <summary>
    /// 安卓端的菜单实现：用 CommunityToolkit.Maui v2 的 <see cref="Popup{T}"/> 显示一张卡片，
    /// 通过 <c>Margin</c> + <c>HorizontalOptions/VerticalOptions = Start</c> 把它放到触发控件旁。
    /// </summary>
    /// <remarks>
    /// v2 删掉了 v1 的 <c>Anchor</c>，弹窗默认在屏幕正中；但 <c>Popup</c> 的 <c>Margin</c> 是相对弹窗页
    /// 左上角的偏移，配合 Start 对齐就能恢复锚定。落点计算在共享层 <see cref="PopupMenuPlacement"/>，
    /// 这里只负责把卡片画出来。
    /// 默认 Padding 15 在“全零”时会被换回来，所以写 0.01 的非零哨兵，保证 Margin 就是卡片左上角。
    /// </remarks>
    public sealed class MauiPopupMenuService : IPopupMenuService
    {
        private static readonly Thickness PaddingSentinel = new Thickness(0.01);

        public async Task<int> ShowMenuAsync(PopupMenuRequest request)
        {
            if (request?.Items == null || request.Items.Count == 0)
            {
                return -1;
            }

            Page page = MainPage.Current;
            if (page == null)
            {
                MauiLog.Write("popup-errors.log", "打开菜单失败：主页面尚未创建");
                return -1;
            }

            PopupSize screen = request.Screen.Width > 0 && request.Screen.Height > 0
                ? request.Screen
                : GetScreenSize(page);
            double maxWidth = Math.Min(request.MaxWidth, Math.Max(0, screen.Width - 2 * request.Margin));
            if (maxWidth <= 0)
            {
                return -1;
            }

            Popup<int?> popup = new Popup<int?>
            {
                HorizontalOptions = LayoutOptions.Start,
                VerticalOptions = LayoutOptions.Start,
                Padding = PaddingSentinel,
                BackgroundColor = Colors.Transparent,
                CanBeDismissedByTappingOutsideOfPopup = true,
            };

            bool selected = false;
            object selectionGate = new object();

            Border card = BuildCard(request, maxWidth, screen, index =>
            {
                // 连点两下不能触发两次关闭
                lock (selectionGate)
                {
                    if (selected)
                    {
                        return;
                    }

                    selected = true;
                }

                _ = CloseAsync(popup, index);
            });
            popup.Content = card;

            PopupSize menuSize = MeasureCard(card, request, screen, maxWidth);
            PopupMenuPlacementResult placement = PopupMenuPlacement.Calculate(
                request.Anchor,
                screen,
                menuSize,
                request.Margin,
                request.Gap);

            // 落点算出来的尺寸要真的作用到卡片上，否则“菜单比屏高”时底边会压到屏幕边缘
            popup.Margin = new Thickness(placement.X, placement.Y, 0, 0);
            card.WidthRequest = placement.Width;
            card.MaximumHeightRequest = placement.Height;
            if (card.Content is ScrollView scroll)
            {
                scroll.MaximumHeightRequest = Math.Max(0, placement.Height - 2 * request.Padding);
            }

            PopupOptions options = new PopupOptions
            {
                PageOverlayColor = Colors.Transparent,
                Shape = null,
                Shadow = null,
            };

            try
            {
                IPopupResult<int?> result = await page.ShowPopupAsync<int?>(popup, options);
                // 点弹窗外/按返回键时 Result 为 null；int? 可以直接读，非空值类型才会抛 PopupResultException
                return result.WasDismissedByTappingOutsideOfPopup ? -1 : result.Result ?? -1;
            }
            catch (PopupNotFoundException)
            {
                // 已被关闭或尚未显示：对调用方等同于取消，不写日志（避免每次取消都刷一行）
                return -1;
            }
            catch (OperationCanceledException)
            {
                MauiLog.Write("popup-errors.log", "打开菜单失败：导航已取消");
                return -1;
            }
            catch (Exception ex)
            {
                MauiLog.Write("popup-errors.log", $"打开菜单失败：{ex}");
                return -1;
            }
        }

        private static Border BuildCard(
            PopupMenuRequest request,
            double maxWidth,
            PopupSize screen,
            Action<int> onSelected)
        {
            VerticalStackLayout stack = new VerticalStackLayout
            {
                Spacing = 0,
            };

            if (!string.IsNullOrEmpty(request.Title))
            {
                stack.Add(new Label
                {
                    Text = request.Title,
                    FontSize = 13,
                    Padding = new Thickness(12, 8, 12, 4),
                    TextColor = Colors.Gray,
                });
            }

            for (int index = 0; index < request.Items.Count; index++)
            {
                PopupMenuItem item = request.Items[index];
                if (item == null)
                {
                    continue;
                }

                VerticalStackLayout row = new VerticalStackLayout
                {
                    Padding = new Thickness(12, 8),
                    Spacing = 2,
                    Opacity = item.IsEnabled ? 1 : 0.4,
                };
                Label textLabel = new Label
                {
                    Text = item.Text ?? string.Empty,
                    FontSize = 16,
                    LineBreakMode = LineBreakMode.WordWrap,
                };
                // 代码里 new 的控件不保证吃到隐式 Label 样式，深色主题下显式给主题色
                textLabel.SetAppThemeColor(Label.TextColorProperty, Color.FromArgb("#212121"), Colors.White);
                row.Add(textLabel);

                if (!string.IsNullOrEmpty(item.Detail))
                {
                    row.Add(new Label
                    {
                        Text = item.Detail,
                        FontSize = 12,
                        LineBreakMode = LineBreakMode.WordWrap,
                        TextColor = Colors.Gray,
                    });
                }

                if (item.IsEnabled)
                {
                    int selectedIndex = index;
                    TapGestureRecognizer tap = new TapGestureRecognizer();
                    tap.Tapped += (_, _) => onSelected(selectedIndex);
                    row.GestureRecognizers.Add(tap);
                }

                stack.Add(row);
            }

            ScrollView scroll = new ScrollView
            {
                Content = stack,
                MaximumHeightRequest = Math.Max(0, screen.Height - 2 * request.Margin),
                VerticalScrollBarVisibility = ScrollBarVisibility.Never,
                // 不显式 Start 的话 ScrollView 会在弹窗页里被拉满，卡片底下会多出一大块空白
                VerticalOptions = LayoutOptions.Start,
            };

            Border card = new Border
            {
                Content = scroll,
                WidthRequest = maxWidth,
                Padding = new Thickness(request.Padding),
                StrokeThickness = 0,
                StrokeShape = new RoundRectangle { CornerRadius = 4 },
                Shadow = new Shadow { Opacity = 0.6f },
                HorizontalOptions = LayoutOptions.Start,
                VerticalOptions = LayoutOptions.Start,
            };
            card.SetAppThemeColor(Border.BackgroundColorProperty, Color.FromArgb("#F5F5F5"), Color.FromArgb("#1F1F1F"));
            return card;
        }

        private static PopupSize MeasureCard(
            Border card,
            PopupMenuRequest request,
            PopupSize screen,
            double maxWidth)
        {
            try
            {
                Size measured = ((IView)card).Measure(maxWidth, screen.Height);
                if (measured.Width > 0 && measured.Height > 0)
                {
                    return new PopupSize(
                        Math.Min(measured.Width, maxWidth),
                        measured.Height);
                }
            }
            catch
            {
                // 测量失败不致命，下面按行高估算
            }

            // 测量失败不致命，但要留痕；估算把 Detail 行也算进去，避免卡片比定位时算的更高
            int detailCount = 0;
            foreach (PopupMenuItem item in request.Items)
            {
                if (!string.IsNullOrEmpty(item?.Detail))
                {
                    detailCount++;
                }
            }

            MauiLog.Write("popup-errors.log", "菜单尺寸测量失败，按行高估算");
            return PopupMenuPlacement.EstimateMenuSize(
                request.Items.Count,
                detailCount,
                !string.IsNullOrEmpty(request.Title),
                maxWidth,
                request.RowHeight,
                request.TitleHeight,
                request.Padding);
        }

        private static async Task CloseAsync(Popup<int?> popup, int index)
        {
            try
            {
                await popup.CloseAsync(index);
            }
            catch (PopupNotFoundException)
            {
                // 已经关闭：幂等忽略
            }
            catch (PopupBlockedException)
            {
                MauiLog.Write("popup-errors.log", "关闭菜单失败：被其它页面挡住");
            }
            catch (OperationCanceledException)
            {
                MauiLog.Write("popup-errors.log", "关闭菜单失败：导航已取消");
            }
            catch (Exception ex)
            {
                // 行点击是 async void 的边缘路径，这里必须兜住，否则未处理异常会杀进程
                MauiLog.Write("popup-errors.log", $"关闭菜单失败：{ex}");
            }
        }

        private static PopupSize GetScreenSize(Page page)
        {
            double width = page.Width;
            double height = page.Height;
            if (width > 0 && height > 0)
            {
                return new PopupSize(width, height);
            }

            DisplayInfo display = DeviceDisplay.MainDisplayInfo;
            double density = display.Density <= 0 ? 1 : display.Density;
            return new PopupSize(display.Width / density, display.Height / density);
        }
    }
}
