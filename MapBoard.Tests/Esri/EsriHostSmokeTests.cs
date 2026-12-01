using Esri.ArcGISRuntime.Geometry;
using Xunit;

namespace MapBoard.Tests.Esri
{
    /// <summary>
    /// 探针：确认 ArcGIS Runtime 的原生能力能不能在普通单元测试宿主（net10.0，无窗口）里使用。
    /// 结论决定 D05/D06/D52 这几条依赖几何的用例是自动化还是降级为手测。
    /// </summary>
    public class EsriHostSmokeTests
    {
        [Fact]
        public void GeometryConstructionAndProjection_WorksInTestHost()
        {
            var point = new MapPoint(120, 30, SpatialReferences.Wgs84);
            var projected = (MapPoint)GeometryEngine.Project(point, SpatialReferences.WebMercator);

            Assert.NotNull(projected);
            Assert.InRange(projected.X, 1.2e7, 1.5e7);
            Assert.InRange(projected.Y, 3.0e6, 4.0e6);
        }
    }
}
