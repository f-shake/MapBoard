package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant

/**
 * 来源粘滞：同一时刻只认一个定位来源。
 *
 * 为什么需要它：应用把能用的 provider 全注册（D91 的教训），同一时刻会有一路以上的来源在报
 * 位置，而且彼此相差几十米到几公里。不指定“现在听谁的”，下游看到的就是一条交替的点——
 * 记录侧表现为里程/分段被撕碎，蓝点侧表现为圆点横跳、精度圈忽大忽小。
 *
 * 规则只有一条：**优先级最高、且还在供数（[holdMillis] 内上报过）的来源说了算**。谁的上报
 * 都算数，包括最终被丢掉的采样——那是“它还活着”的证据，否则室内 gps 连续只报粗定位就会被
 * 误判成断供，让低优先级来源趁机接手。
 *
 * 为什么不让“更准的那个”随时接手：两个都“合理”的来源按精度来回换，正是本类要压住的问题。
 * 优先来源精度变差不该靠换源解决，而该由下游的精度门限处理——采点侧对所有来源都按 100 米拦
 * （`TrackPointFilter.maxAccuracyMeters`），蓝点侧只拦低可信来源（见 `BestFixFilter` 的取舍说明）。
 *
 * 采点（[TrackPointFilter]）与蓝点（`BestFixFilter`）共用这一个实现：2026-12-12 小米14 上
 * “蓝点在 gps 与 fused 之间抽动”的成因，正是两边各有一套规则——记录侧早就有粘滞，蓝点侧只压
 * `network`，而小米的 `fused` 其实是网络定位（`dumpsys location` 里 `flpProvider=network`），
 * 于是它每颗都进了蓝点。
 */
class SourceStickiness(
    private val holdMillis: Long = DEFAULT_HOLD_MS,
    /**
     * 排在 `gps` 之前的来源名（调试注入器）。
     *
     * 注入器是自定义 provider，内置优先级认不出它；模拟器上 `gps`/`fused` 一直报同一个固定的
     * 错误坐标、每秒都在回调，注入的真实轨迹会被粘滞规则**永久饿死**（实测 100 秒 0 个点）。
     */
    private val preferredProviders: List<String> = emptyList(),
) {

    /** 每个来源最近一次上报的时刻；**被拒的采样也算**，它证明这个来源还活着。 */
    private val arrivalByProvider = mutableMapOf<String, Instant>()

    /** 记下这一次上报；调用方应当在“精度/策略判断之前”调用它。 */
    fun observe(sample: LocationSample) {
        arrivalByProvider[sample.provider] = sample.timeUtc
    }

    /**
     * 当前该听哪个来源。
     *
     * 只在 [holdMillis] 内有上报的来源里挑，取优先级最高的那个；全部断供时返回 `null`
     * （调用方放行——此时没有“更好的来源”可选，谁来都得接）。
     */
    fun activeProvider(now: Instant): String? {
        val oldest = now.toEpochMilli() - holdMillis
        return arrivalByProvider.entries
            .filter { it.value.toEpochMilli() >= oldest }
            .minByOrNull { priorityOf(it.key) }
            ?.key
    }

    /**
     * [provider] 现在是不是“该听的那个”。
     *
     * 没有任何来源在供数时返回 `true`：不能因为“谁都没在报”就把下一颗点也丢掉。
     * 名字比较忽略大小写——框架给的名字是小写，但注入器与厂商 provider 不保证。
     */
    fun isActive(provider: String, now: Instant): Boolean {
        val active = activeProvider(now) ?: return true
        return active.equals(provider, ignoreCase = true)
    }

    /** 清空历史，开始新会话时用。 */
    fun reset() {
        arrivalByProvider.clear()
    }

    /** 越小越优先。名单外的来源排在最后（不认识的一律当兜底）。 */
    private fun priorityOf(provider: String): Int {
        val name = provider.lowercase()
        // 先看调用方指定的优先名单（调试注入器），再落到内置优先级
        val preferred = preferredProviders.indexOfFirst { it.equals(name, ignoreCase = true) }
        if (preferred >= 0) return preferred
        val offset = preferredProviders.size
        return offset + when (name) {
            PROVIDER_GPS -> PRIORITY_GPS
            PROVIDER_FUSED -> PRIORITY_FUSED
            PROVIDER_NETWORK -> PRIORITY_NETWORK
            else -> PRIORITY_OTHER
        }
    }

    companion object {
        /** 优先来源断供多久之后，低优先级来源才接手。 */
        const val DEFAULT_HOLD_MS = 15_000L

        fun rankOf(provider: String): Int = when (provider.lowercase()) {
            PROVIDER_GPS -> RANK_GPS
            PROVIDER_FUSED -> RANK_FUSED
            PROVIDER_NETWORK -> RANK_NETWORK
            else -> RANK_OTHER
        }

        const val PROVIDER_GPS = "gps"
        const val PROVIDER_FUSED = "fused"
        const val PROVIDER_NETWORK = "network"

        /**
         * 可信度（数字越大越可信），只用来回答“这颗够不够格过精度门限”。
         *
         * 与 [PRIORITY_GPS] 那一套刻意不同：未知来源（[RANK_OTHER]）比 `network` 高——不知道
         * 质量就不该把它当成网络定位压掉；而抢占顺序里 `network` 在未知来源之前，因为已知的
         * 三路互相之间的分寸是确定的。
         */
        const val RANK_GPS = 3
        const val RANK_FUSED = 2
        const val RANK_OTHER = 1
        const val RANK_NETWORK = 0

        /** 抢占顺序：`gps` > `fused` > `network` > 其它（未知来源垫底）。 */
        private const val PRIORITY_GPS = 0
        private const val PRIORITY_FUSED = 1
        private const val PRIORITY_NETWORK = 2
        private const val PRIORITY_OTHER = 3
    }
}
