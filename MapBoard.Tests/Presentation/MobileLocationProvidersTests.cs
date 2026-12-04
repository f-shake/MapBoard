using MapBoard.Presentation.Services;
using Xunit;

namespace MapBoard.Tests.Presentation
{
    /// <summary>
    /// 安卓定位提供者兜底选择：设备没有 GPS（Wi-Fi 平板）时必须退到融合/网络，
    /// 只有连一个可用源都没有时才返回 null（调用方据此给可读错误）。
    /// </summary>
    public class MobileLocationProvidersTests
    {
        [Fact]
        public void Select_PrefersGps_WhenAvailable()
        {
            string provider = MobileLocationProviders.Select(["network", "fused", "gps"], ["fused", "gps"]);

            Assert.Equal(MobileLocationProviders.Gps, provider);
        }

        [Fact]
        public void Select_FallsBackToFused_WhenGpsMissing()
        {
            string provider = MobileLocationProviders.Select(["network", "fused"], ["network", "fused"]);

            Assert.Equal(MobileLocationProviders.Fused, provider);
        }

        [Fact]
        public void Select_FallsBackToNetwork_WhenOnlyNetworkAvailable()
        {
            string provider = MobileLocationProviders.Select(["network"], ["network"]);

            Assert.Equal(MobileLocationProviders.Network, provider);
        }

        [Fact]
        public void Select_ReturnsNull_WhenNoProviderAvailable()
        {
            Assert.Null(MobileLocationProviders.Select([], []));
            Assert.Null(MobileLocationProviders.Select(null, null));
            Assert.Null(MobileLocationProviders.Select(["passive"], ["passive"]));
        }

        [Fact]
        public void Select_IgnoresProvidersThatExistButAreDisabled()
        {
            string provider = MobileLocationProviders.Select(["gps", "fused"], ["fused"]);

            Assert.Equal(MobileLocationProviders.Fused, provider);
        }

        [Fact]
        public void Select_ReturnsNull_WhenProvidersExistButAllAreDisabled()
        {
            Assert.Null(MobileLocationProviders.Select(["gps", "fused", "network"], []));
        }

        [Fact]
        public void SelectPreferringEnabled_FallsBackToAvailable_WhenNothingIsEnabled()
        {
            string provider = MobileLocationProviders.SelectPreferringEnabled(["gps", "fused", "network"], []);

            Assert.Equal(MobileLocationProviders.Gps, provider);
        }

        [Fact]
        public void SelectPreferringEnabled_ReturnsNull_WhenNoProviderExists()
        {
            Assert.Null(MobileLocationProviders.SelectPreferringEnabled([], []));
            Assert.Null(MobileLocationProviders.SelectPreferringEnabled(null, null));
        }

        [Fact]
        public void Select_TreatsMissingEnabledListAsAllAvailable()
        {
            string provider = MobileLocationProviders.Select(["fused"]);

            Assert.Equal(MobileLocationProviders.Fused, provider);
        }
    }
}
