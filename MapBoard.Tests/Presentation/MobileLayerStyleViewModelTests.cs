using MapBoard.Model;
using MapBoard.Presentation.ViewModels.Mobile;
using System;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// <see cref="LayerStyleViewModel"/> 的契约测试：克隆副本的初值、副本与原图层的隔离、
    /// 克隆失败与空参数的错误路径。
    /// </summary>
    /// <remarks>
    /// <see cref="LayerStyleViewModel.Apply"/> 会调用 <c>StyleUtility.ApplyStyle</c>，后者要写真实的
    /// Esri <c>FeatureLayer</c>；测试工程里没有地图控件/地理数据库，所以“应用写回”这段不在这里硬造，
    /// 由安卓真机手测覆盖。
    /// </remarks>
    public class MobileLayerStyleViewModelTests
    {
        private static MobileFakeLayer CreateLayer()
        {
            return new MobileFakeLayer
            {
                Name = "图层一",
                Fields =
                [
                    new FieldInfo("name", "名称", FieldInfoType.Text),
                ],
                Labels =
                [
                    new LabelInfo { WhereClause = "x > 1" },
                ],
            };
        }

        [Fact]
        public void Constructor_NullLayer_Throws()
        {
            Assert.Throws<ArgumentNullException>(() => new LayerStyleViewModel(null));
        }

        [Fact]
        public void Constructor_WhenCloneIsNotLayer_ThrowsInvalidOperation()
        {
            MobileFakeLayer layer = CreateLayer();
            layer.BreakClone = true;

            InvalidOperationException exception = Assert.Throws<InvalidOperationException>(() => new LayerStyleViewModel(layer));

            Assert.Equal("图层克隆失败", exception.Message);
        }

        [Fact]
        public void Constructor_EditsCopyNotOriginalInstance()
        {
            MobileFakeLayer layer = CreateLayer();

            LayerStyleViewModel viewModel = new LayerStyleViewModel(layer);

            Assert.NotSame(layer, viewModel.Layer);
            Assert.Equal("图层一", viewModel.Layer.Name);
            Assert.Single(viewModel.Layer.Fields);
            Assert.Single(viewModel.Layer.Labels);
        }

        [Fact]
        public void CloneChanges_DoNotLeakIntoOriginalBeforeApply()
        {
            MobileFakeLayer layer = CreateLayer();
            LayerStyleViewModel viewModel = new LayerStyleViewModel(layer);

            viewModel.Layer.Name = "改名后";
            viewModel.Layer.LayerVisible = false;
            viewModel.Layer.Display.Opacity = 0.25;
            viewModel.Layer.Interaction.CanEdit = false;
            viewModel.Layer.Renderer.KeyFieldName = "name";
            viewModel.Layer.Fields[0].DisplayName = "新别名";

            Assert.Equal("图层一", layer.Name);
            Assert.True(layer.LayerVisible);
            Assert.Equal(1d, layer.Display.Opacity);
            Assert.True(layer.Interaction.CanEdit);
            Assert.Null(layer.Renderer.KeyFieldName);
            Assert.Equal("名称", layer.Fields[0].DisplayName);
        }

        [Fact]
        public void ApplyCommand_IsExecutable()
        {
            LayerStyleViewModel viewModel = new LayerStyleViewModel(CreateLayer());

            Assert.True(viewModel.ApplyCommand.CanExecute(null));
        }

        [Fact]
        public void Apply_WritesClonedSettingsBackToOriginalBeforeTouchingEsriLayer()
        {
            MobileFakeLayer raw = CreateLayer();
            LayerStyleViewModel viewModel = new LayerStyleViewModel(raw);
            viewModel.Layer.Display.Opacity = 0.5;
            viewModel.Layer.Renderer.KeyFieldName = "name";
            viewModel.Layer.Interaction.CanEdit = false;

            // 假图层没有真实 Esri FeatureLayer，ApplyStyle 这一步必然失败；
            // 但 VM 的写回顺序是先拷四个设置属性、再调 ApplyStyle，所以这里能验证写回本身。
            Record.Exception(() => viewModel.Apply());

            Assert.Same(viewModel.Layer.Display, raw.Display);
            Assert.Same(viewModel.Layer.Renderer, raw.Renderer);
            Assert.Same(viewModel.Layer.Labels, raw.Labels);
            Assert.Same(viewModel.Layer.Interaction, raw.Interaction);
            Assert.Equal(0.5, raw.Display.Opacity);
            Assert.Equal("name", raw.Renderer.KeyFieldName);
            Assert.False(raw.Interaction.CanEdit);
        }
    }
}
