using System;
using System.Collections.Generic;

namespace MapBoard.Presentation.Services
{
    /// <summary>
    /// 安卓定位提供者的兜底选择。设备可能没有 GPS 硬件（例如 Wi-Fi 平板只有融合/网络定位），
    /// 直接请求 <c>gps</c> 会抛 <c>provider "gps" does not exist</c>，所以这里按
    /// GPS → 融合 → 网络 的顺序挑一个设备真正可用的提供者。
    /// </summary>
    /// <remarks>
    /// 纯逻辑，不引用安卓类型，方便在单测里覆盖“没有 GPS”“连融合也没有”等组合。
    /// </remarks>
    public static class MobileLocationProviders
    {
        /// <summary>GPS 提供者名（与 Android <c>LocationManager.GpsProvider</c> 一致）。</summary>
        public const string Gps = "gps";

        /// <summary>融合定位提供者名。</summary>
        public const string Fused = "fused";

        /// <summary>网络定位提供者名。</summary>
        public const string Network = "network";

        private static readonly string[] Preference = { Gps, Fused, Network };

        /// <summary>
        /// 按“存在且已启用”的优先级选择一个提供者。
        /// </summary>
        /// <param name="availableProviders">设备存在的提供者（Android <c>GetProviders(false)</c>）。</param>
        /// <param name="enabledProviders">当前已启用的提供者（Android <c>GetProviders(true)</c>）；传 null 表示与 available 相同。</param>
        /// <returns>提供者名；没有任何同时“存在且启用”的定位源时返回 <see langword="null"/>。</returns>
        public static string Select(IEnumerable<string> availableProviders, IEnumerable<string> enabledProviders = null)
        {
            HashSet<string> available = new(availableProviders ?? Array.Empty<string>(), StringComparer.Ordinal);
            HashSet<string> enabled = enabledProviders is null
                ? available
                : new HashSet<string>(enabledProviders, StringComparer.Ordinal);

            foreach (string name in Preference)
            {
                if (available.Contains(name) && enabled.Contains(name))
                {
                    return name;
                }
            }

            return null;
        }

        /// <summary>
        /// 先按“存在且已启用”选择；定位总开关关闭（enabled 为空）时退回“只要存在就注册”。
        /// </summary>
        /// <remarks>
        /// Android 只对“provider 不存在”抛 <c>IllegalArgumentException</c>，对“provider 被禁用”的请求
        /// 仍会注册并等用户打开定位后自动恢复上报。因此这里不能在 enabled 为空时直接判定设备没有定位服务，
        /// 否则用户关一次定位，轨迹记录和地图定位都会立即失败。
        /// </remarks>
        public static string SelectPreferringEnabled(IEnumerable<string> availableProviders, IEnumerable<string> enabledProviders)
        {
            return Select(availableProviders, enabledProviders) ?? Select(availableProviders, availableProviders);
        }
    }
}
