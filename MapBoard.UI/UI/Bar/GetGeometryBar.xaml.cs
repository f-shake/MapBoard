using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.ViewModels.Bars;
using System;
using System.Windows;
using System.Windows.Controls;

namespace MapBoard.UI.Bar
{
    /// <summary>
    /// 获取图形条。状态在 <see cref="GetGeometryBarViewModel"/>；展开动画仍由 <see cref="BarBase"/> 播放。
    /// </summary>
    public partial class GetGeometryBar : BarBase
    {
        public GetGeometryBar()
        {
            InitializeComponent();
        }

        /// <summary>
        /// 条的状态。
        /// </summary>
        public GetGeometryBarViewModel ViewModel { get; private set; }

        protected override ExpandDirection ExpandDirection => ExpandDirection.Down;

        public override void Initialize()
        {
            ViewModel = new GetGeometryBarViewModel(MapView.Interaction);
            DataContext = ViewModel;
            ViewModel.OpenStateChanged += ViewModel_OpenStateChanged;
            MapView.Interaction.StateChanged += Interaction_StateChanged;
        }

        private void ViewModel_OpenStateChanged(object sender, EventArgs e)
        {
            if (ViewModel.ShouldBeOpen)
            {
                Expand();
            }
            else
            {
                Collapse();
            }
        }

        private void Interaction_StateChanged(object sender, InteractionStateChangedEventArgs e)
        {
            ViewModel.Refresh(e);
        }

        /// <summary>
        /// 单击取消按钮
        /// </summary>
        private void CancelButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Cancel();
        }

        /// <summary>
        /// 单击完成按钮
        /// </summary>
        private void OkButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Ok();
        }
    }
}
