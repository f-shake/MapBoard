using Esri.ArcGISRuntime.Geometry;
using MapBoard.Util;
using Xunit;

namespace MapBoard.Tests.Util
{
    /// <summary>
    /// 经纬度到 Slippy Map 瓦片坐标的换算（Web 墨卡托金字塔）。
    /// 期望值按标准公式独立算好写死，避免“用实现测实现”。
    /// </summary>
    public class TileLocationUtilityTests
    {
        private const double BeijingLat = 39.9075;
        private const double BeijingLng = 116.3913;

        [Fact]
        public void GeoPointToTile_Beijing_Level10()
        {
            var point = new MapPoint(BeijingLng, BeijingLat);

            var tile = TileLocationUtility.GeoPointToTile(point, 10);

            Assert.Equal((843, 388), tile);
        }

        [Fact]
        public void GeoPointToTile_Beijing_Level12()
        {
            var point = new MapPoint(BeijingLng, BeijingLat);

            var tile = TileLocationUtility.GeoPointToTile(point, 12);

            Assert.Equal((3372, 1552), tile);
        }

        [Fact]
        public void GeoPointToTile_MatchesSlippyMapFormula()
        {
            var point = new MapPoint(BeijingLng, BeijingLat);

            Assert.Equal(
                TileLocationUtility.GetSlippyMapTile(BeijingLat, BeijingLng, 11),
                TileLocationUtility.GeoPointToTile(point, 11));
        }

        [Fact]
        public void Level0_IsAlwaysTheOnlyTile()
        {
            var greenwich = TileLocationUtility.GeoPointToTile(new MapPoint(0, 0), 0);
            var beijing = TileLocationUtility.GeoPointToTile(new MapPoint(BeijingLng, BeijingLat), 0);

            Assert.Equal((0, 0), greenwich);
            Assert.Equal((0, 0), beijing);
        }

        [Fact]
        public void HigherLevel_IncreasesTileIndex()
        {
            var level10 = TileLocationUtility.GeoPointToTile(new MapPoint(BeijingLng, BeijingLat), 10);
            var level14 = TileLocationUtility.GeoPointToTile(new MapPoint(BeijingLng, BeijingLat), 14);

            Assert.True(level14.x > level10.x);
            Assert.True(level14.y > level10.y);
        }

        [Fact]
        public void LatitudeAndLongitude_AreNotSwapped()
        {
            var normal = TileLocationUtility.GetSlippyMapTile(BeijingLat, BeijingLng, 10);
            var swapped = TileLocationUtility.GetSlippyMapTile(BeijingLng, BeijingLat, 10);

            Assert.NotEqual(normal, swapped);
        }

        [Fact]
        public void SouthernHemisphere_HasLargerYTile()
        {
            // 悉尼：南半球 → 瓦片行号落在金字塔下半部分（z10 共 1024 行，大于 511）
            var tile = TileLocationUtility.GetSlippyMapTile(-33.8688, 151.2093, 10);

            Assert.InRange(tile.x, 900, 970);
            Assert.InRange(tile.y, 512, 1023);
        }
    }
}
