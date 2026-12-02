using Esri.ArcGISRuntime.Data;
using Esri.ArcGISRuntime.Geometry;
using MapBoard.Mapping;
using MapBoard.Mapping.Model;
using MapBoard.Model;
using MapBoard.Presentation.Models;
using MapBoard.Presentation.ViewModels.Bars;
using MapBoard.Presentation.ViewModels.Dialogs;
using MapBoard.Presentation.ViewModels.Gpx;
using MapBoard.Presentation.ViewModels.Panels;
using System;
using System.Linq;
using System.Threading.Tasks;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// B8 迁移后的 ViewModel 契约与缺陷回归。
    /// </summary>
    public class B8ViewModelTests
    {
        private static InteractionStateChangedEventArgs State(
            BoardTask task,
            EditMode mode,
            bool canUndo = false,
            bool canRedo = false,
            bool hasVertex = false,
            IMapLayerInfo layer = null)
        {
            return new InteractionStateChangedEventArgs(
                task, mode, canUndo, canRedo, hasVertex, Array.Empty<Feature>(), Array.Empty<Feature>(), layer);
        }

        [Fact]
        public void SearchPanelViewModel_Radius_ClampedToOneHundredThroughFiftyThousand()
        {
            SearchPanelViewModel vm = new SearchPanelViewModel(
                new FakePoiSearchService(), new FakeOverlayService(), new NoopDialogService(), new FakeLogger());

            vm.Radius = 50;
            Assert.Equal(100, vm.Radius);

            vm.Radius = 99999;
            Assert.Equal(50000, vm.Radius);

            vm.Radius = 2000;
            Assert.Equal(2000, vm.Radius);
        }

        [Fact]
        public void ReGeoCodePanelViewModel_Radius_ClampedToOneThroughThreeThousand()
        {
            ReGeoCodePanelViewModel vm = new ReGeoCodePanelViewModel(
                new FakeReGeoCodeService(), new FakeOverlayService(), new NoopDialogService(), new FakeLogger(),
                p => new MapPoint(p.Longitude, p.Latitude, SpatialReferences.Wgs84));

            vm.Radius = 0;
            Assert.Equal(1, vm.Radius);

            vm.Radius = 99999;
            Assert.Equal(3000, vm.Radius);
        }

        [Fact]
        public void MeasureBarViewModel_Refresh_LengthModeSetsTitles()
        {
            MeasureBarViewModel vm = new MeasureBarViewModel(new FakeMapInteractionService());

            vm.Refresh(State(BoardTask.Draw, EditMode.MeasureLength));

            Assert.True(vm.ShouldBeOpen);
            Assert.Equal("长度：", vm.LengthTitle);
            Assert.Equal("0米", vm.Length);
        }

        [Fact]
        public void GetGeometryBarViewModel_Refresh_OnlyOpensForGetGeometry()
        {
            GetGeometryBarViewModel vm = new GetGeometryBarViewModel(new FakeMapInteractionService());

            vm.Refresh(State(BoardTask.Draw, EditMode.Create));
            Assert.False(vm.ShouldBeOpen);

            vm.Refresh(State(BoardTask.Draw, EditMode.GetGeometry));
            Assert.True(vm.ShouldBeOpen);
        }

        [Fact]
        public void AttributesBarViewModel_Refresh_OpensForCreate()
        {
            AttributesBarViewModel vm = new AttributesBarViewModel(new FakeMapInteractionService());

            vm.Refresh(State(BoardTask.Draw, EditMode.Create));
            Assert.True(vm.ShouldBeOpen);

            vm.Refresh(State(BoardTask.Ready, EditMode.None));
            Assert.False(vm.ShouldBeOpen);
        }

        [Fact]
        public void SelectionBarViewModel_Refresh_NoLayerDisablesActions()
        {
            SelectionBarViewModel vm = new SelectionBarViewModel(new FakeMapInteractionService());

            vm.Refresh(State(BoardTask.Select, EditMode.None));

            Assert.True(vm.ShouldBeOpen);
            Assert.False(vm.CanEdit);
            Assert.False(vm.CanCut);
            Assert.False(vm.CanDelete);
            Assert.Null(vm.Attributes);
        }

        [Fact]
        public void EditionBarViewModel_Commands_RouteToFacade()
        {
            FakeMapInteractionService interaction = new FakeMapInteractionService();
            EditionBarViewModel vm = new EditionBarViewModel(interaction);

            vm.Ok();
            vm.Cancel();
            vm.Undo();
            vm.Redo();
            vm.DeleteSelectedVertex();

            Assert.Equal(1, interaction.StopAndSaveCount);
            Assert.Equal(1, interaction.CancelCount);
            Assert.Equal(1, interaction.UndoCount);
            Assert.Equal(1, interaction.RedoCount);
            Assert.Equal(1, interaction.DeleteVertexCount);
        }

        [Fact]
        public void CreateLayerViewModel_ValidateFields_RejectsDuplicateAndEmpty()
        {
            CreateLayerViewModel vm = new CreateLayerViewModel(
                new MapLayerCollection(), null, new FakeLogger());

            vm.AddField();
            vm.Fields[0].Name = "a";
            vm.Fields[0].DisplayName = "a";
            Assert.True(vm.ValidateFields());

            vm.AddField();
            vm.Fields[1].Name = "a";
            vm.Fields[1].DisplayName = "b";
            Assert.False(vm.ValidateFields());

            vm.Fields[1].Name = "c";
            vm.Fields[1].DisplayName = "";
            Assert.False(vm.ValidateFields());
        }

        [Fact]
        public void AddWmsLayerViewModel_TypeName_UsesBaseLayerTypeName()
        {
            AddWmsLayerViewModel vm = new AddWmsLayerViewModel(BaseLayerType.WmsLayer, new FakeLogger());

            Assert.Equal("WMS", vm.TypeName);
            Assert.Equal("图层", vm.LayerName);
        }

        [Fact]
        public void SelectFeatureViewModel_Refresh_IgnoresLessThanTwo()
        {
            SelectFeatureViewModel vm = new SelectFeatureViewModel(new FakeMapInteractionService(), new MapLayerCollection());

            vm.Refresh(Array.Empty<Feature>());

            Assert.Null(vm.SelectedFeatures);
            Assert.Null(vm.Message);
        }

        [Fact]
        public void ShowImageViewModel_ClearConvertedImages_ResetsImageUri()
        {
            ShowImageViewModel vm = new ShowImageViewModel(new FakeSettingsService(), new FakeLogger());

            vm.ClearConvertedImages();

            Assert.Null(vm.ImageUri);
        }

        [Fact]
        public void QueryFeaturesViewModel_CancelGeometry_ClearsGeometry()
        {
            QueryFeaturesViewModel vm = new QueryFeaturesViewModel(
                new FakeMapInteractionService(), new MapLayerCollection(), new NoopDialogService(), new FakeLogger());
            vm.SetGeometry(new Envelope(0, 0, 1, 1, SpatialReferences.Wgs84));
            Assert.NotNull(vm.Parameters.Geometry);

            vm.CancelGeometry();

            Assert.Null(vm.Parameters.Geometry);
        }

        [Fact]
        public async Task GpxWindowViewModel_LoadHistory_MissingFileReturnsEmpty()
        {
            GpxWindowViewModel vm = new GpxWindowViewModel(new FakeLogger(), new NoopDialogService());

            var files = await vm.LoadHistoryAsync(System.IO.Path.Combine(System.IO.Path.GetTempPath(), Guid.NewGuid().ToString("N") + ".txt"));

            Assert.Empty(files);
        }
    }
}
