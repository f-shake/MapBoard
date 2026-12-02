using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.ViewModels.Bars;
using System;
using System.Windows;
using System.Windows.Controls;
using PresentationGeometryUpdatedEventArgs = MapBoard.Presentation.Models.GeometryUpdatedEventArgs;

namespace MapBoard.UI.Bar
{
    /// <summary>
    /// 测量条。数值与模式判断在 <see cref="MeasureBarViewModel"/>；展开动画仍由 <see cref="BarBase"/> 播放。
    /// </summary>
    public partial class MeasureBar : BarBase
    {
        public MeasureBar()
        {
            InitializeComponent();
        }

        /// <summary>
        /// 条的状态。
        /// </summary>
        public MeasureBarViewModel ViewModel { get; private set; }

        public override double ExpandDistance => 28;

        protected override ExpandDirection ExpandDirection => ExpandDirection.Down;

        public override void Initialize()
        {
            ViewModel = new MeasureBarViewModel(MapView.Interaction);
            DataContext = ViewModel;
            ViewModel.OpenStateChanged += ViewModel_OpenStateChanged;
            MapView.Interaction.StateChanged += Interaction_StateChanged;
            MapView.Interaction.GeometryChanged += Interaction_GeometryChanged;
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

        private void Interaction_GeometryChanged(object sender, PresentationGeometryUpdatedEventArgs e)
        {
            ViewModel.UpdateGeometry(e.Geometry);
        }

        /// <summary>
        /// 单击取消按钮
        /// </summary>
        private void CancelButton_Click(object sender, RoutedEventArgs e)
        {
            ViewModel.Cancel();
        }
    }
}
