using MapBoard.Mapping;
using System;
using System.ComponentModel;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Media;
using System.Windows.Media.Animation;
using MapBoard.UI.Services;
using MapBoard.Wpf;

namespace MapBoard.UI.Bar
{
    /// <summary>
    /// 位于地图上方或右侧的条状操作面板。
    /// </summary>
    /// <remarks>
    /// B8 把状态迁进各自 ViewModel 后，这个基类只负责展开/收拢动画与地图引用；
    /// 不再实现 <c>INotifyPropertyChanged</c>，也不再暴露 <c>Attributes</c>/<c>Layers</c>
    /// （XAML 现在绑的是 ViewModel）。
    /// </remarks>
    public abstract class BarBase : Grid
    {
        /// <summary>
        /// 展开动画
        /// </summary>
        private readonly DoubleAnimation animation;

        /// <summary>
        /// 展开动画板
        /// </summary>
        private readonly Storyboard storyboard = new Storyboard();

        /// <summary>
        /// 跟随宿主窗口的底色，让工具条与标题栏、面板看起来是同一层。
        /// 用绑定而不是克隆：主题在设置里是实时切换的，克隆值会停在切换前的颜色。
        /// </summary>
        private void BarBase_Loaded_MatchWindowBackground(object sender, RoutedEventArgs e)
        {
            Loaded -= BarBase_Loaded_MatchWindowBackground;
            Window host = Window.GetWindow(this);
            if (host?.Background is SolidColorBrush)
            {
                SetBinding(BackgroundProperty, new Binding(nameof(Window.Background))
                {
                    Source = host,
                    Mode = BindingMode.OneWay,
                });
            }
        }

        public BarBase() : base()
        {
            // 不把 DataContext 设成自己：各 Bar 的 ViewModel 要等 MainWindow 在 LoadAsync 之后
            // 调用 Initialize() 才能建。这期间如果绑到 Bar 实例上，XAML 会为每个已迁走的属性
            // 记一条“找不到属性”的绑定错误（BindingDiagnostics 会把它算进启动基线）。
            // 设 null 阻断继承，等 Initialize() 里再设成 ViewModel。
            DataContext = null;

            switch (ExpandDirection)
            {
                case ExpandDirection.Down:
                    RenderTransform = new TranslateTransform(0, -ExpandDistance);
                    break;

                case ExpandDirection.Up:
                    RenderTransform = new TranslateTransform(0, ExpandDistance);

                    break;

                case ExpandDirection.Left:
                    RenderTransform = new TranslateTransform(ExpandDistance, 0);
                    break;

                case ExpandDirection.Right:
                    RenderTransform = new TranslateTransform(-ExpandDistance, 0);
                    break;
            }
            // 与窗口标题栏/面板同一套底色。原来是 AltHigh（纯黑），和上方的深灰窗口底色断成两层。
            // 和宿主窗口同一块底色：窗口自身是 #202020，主题里的 ChromeMedium 是 #1F1F1F，
            // 差一级在灰底上能看出分界。取窗口的画刷而不是写死颜色，换主题时才不会对不上。
            SetResourceReference(BackgroundProperty, "SystemControlBackgroundChromeMediumBrush");
            Loaded += BarBase_Loaded_MatchWindowBackground;
            string path = ExpandDirection switch
            {
                ExpandDirection.Down or ExpandDirection.Up => "(Grid.RenderTransform).(TranslateTransform.Y)",
                ExpandDirection.Left or ExpandDirection.Right => "(Grid.RenderTransform).(TranslateTransform.X)",
                _ => throw new InvalidEnumArgumentException()
            };
            animation = new DoubleAnimation(0, TimeSpan.FromSeconds(0.5))
                .SetInOutCubicEase()
                .SetStoryboard(path, this)
                .AddTo(storyboard);
        }

        /// <summary>
        /// 默认的伸出距离
        /// </summary>
        public static double DefaultBarDistance { get; } = 56;

        /// <summary>
        /// 展开距离
        /// </summary>
        public virtual double ExpandDistance { get; } = DefaultBarDistance;

        /// <summary>
        /// 是否已经被展开
        /// </summary>
        public bool IsOpen { get; private set; }

        /// <summary>
        /// 地图
        /// </summary>
        public MainMapView MapView { get; set; }

        /// <summary>
        /// 对话框工厂。XAML 实例化的条不能构造注入，由宿主窗口在 Initialize 之前转交（B11.1）。
        /// </summary>
        public DialogFactory DialogFactory { get; set; }

        /// <summary>
        /// 展开方向
        /// </summary>
        protected abstract ExpandDirection ExpandDirection { get; }

        /// <summary>
        /// 收拢
        /// </summary>
        /// <exception cref="InvalidEnumArgumentException"></exception>
        public void Collapse()
        {
            if (!IsOpen)
            {
                return;
            }
            IsOpen = false;
            animation.To = ExpandDirection switch
            {
                ExpandDirection.Left or ExpandDirection.Up => ExpandDistance,
                ExpandDirection.Right or ExpandDirection.Down => -ExpandDistance,
                _ => throw new InvalidEnumArgumentException()
            };
            storyboard.Begin();
        }

        /// <summary>
        /// 展开
        /// </summary>
        public void Expand()
        {
            if (IsOpen)
            {
                return;
            }
            IsOpen = true;
            animation.To = 0;
            storyboard.Begin();
        }

        /// <summary>
        /// 初始化
        /// </summary>
        public virtual void Initialize()
        { }
    }
}
