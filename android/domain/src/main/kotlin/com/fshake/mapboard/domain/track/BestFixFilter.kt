package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant

/**
 * 蓝点专用的“优选修正流”。
 *
 * 为什么需要它：记录侧要的是“忠实”，所以 `ProviderPlan` 把能用的 provider 全注册、谁先回调谁算，
 * 再由 `TrackPointFilter` 按跳变与精度决定落不落库。蓝点要的是“看起来稳”，吃的却是同一条合并流——
 * 多个来源交替上报时，圆点会在几个位置之间横跳、精度圈忽大忽小、朝向箭头时有时无。
 *
 * 两条规则：
 *
 * 1. **来源粘滞**（[SourceStickiness]，与采点策略同一份实现）：优先级最高的来源还在供数时，别的
 *    来源一律不给蓝点。2026-12-12 小米14 的病态就是它的缺失——`dumpsys location` 里这台机器的
 *    `fused` 是网络定位（`flpProvider=network`，hAcc 25 米），它每颗都进了蓝点，和 `gps`
 *    （hAcc 20.49 米）交替，同一时刻两颗位置相差约 95 米，于是圆点抽动、圈的半径在帧间跳。
 *    旧版只压 `network` 与“精度差于 100 米的低优先级点”，`fused` 正好从两条缝里漏过去。
 * 2. **精度门限**：精度差于 [maxAccuracyMeters] 的采样在“有更好来源在场”时不驱动蓝点。它比
 *    来源粘滞更耐心（[coarseSilenceMillis]），因为一颗几百米的点在图上是一大块圈，比“停一下”更讨厌。
 *
 * **换源只有一个入口：保持窗口到期**（[holdMillis] 内没有任何更高优先级的来源报点）。为什么不再
 * 给“沉默几秒就放行一颗”的破例：那种破例必然意味着换源（更高优先级的来源还在窗口内），于是
 * `gps` 停 6 秒、蓝点跳到 95 米外的网络定位、`gps` 回来再跳回来——用户报的“定位变来变去”只是
 * 频率从每秒一次降到每次断档一次。窗口到期才是“前一个来源真的不在了”，那才值得换。
 * 代价：`gps` 断档时蓝点最多停在最后一颗好点上约 [holdMillis]（步行 15 秒约 20 米），不跳。
 *
 * 三条边界，都是为了“不许把点全过滤光”：
 * - 从未**接受过** `gps`/`fused` 的点时（刚启动，或设备只有 `network`），不按精度筛，来什么用什么；
 * - 上次接受 `gps`/`fused` 的点已经过去 [highRankValidMillis] 时，不再按精度筛；
 * - 所有来源都超出保持窗口时 [SourceStickiness.isActive] 一律放行（谁来都得接），所以“没有来源
 *   在报”不会把蓝点锁死；当前来源自己报的粗定位由 [coarseSilenceMillis] 兜底放行。
 *
 * **已知取舍**：`gps`/`fused` 自己报的粗定位不受 [maxAccuracyMeters] 约束。粘滞把它们钉成当前
 * 来源之后，室内 `gps` 报 150~500 米时蓝点会跟着它、圈一直很大，也不会自动让位给更准的其它来源。
 * 这与记录侧“不按精度换源”的取舍同源（见 `TrackPointFilter` 的代价一段：按精度动态换源会在两个
 * 都合理的来源之间来回跳，正是要压住的现象）。本批刻意不改；真要让位，得先把设置里的
 * “只用高精度来源”接线到本类——它目前只影响记录，蓝点不读它。在这里加抖动不是选项。
 *
 * 时间一律取采样自带的 `timeUtc`，不读系统时钟：采样流在测试里可以任意构造时间。
 */
class BestFixFilter(
    /** 来源保持窗口：与采点策略共用同一个默认值（15 秒）。优先来源这么久没再报点，才让下一路接手。 */
    private val holdMillis: Long = SourceStickiness.DEFAULT_HOLD_MS,
    private val highRankValidMillis: Long = HIGH_RANK_VALID_MS,
    private val maxAccuracyMeters: Float = MAX_ACCURACY_METERS,
    private val coarseSilenceMillis: Long = COARSE_SILENCE_MS,
    /**
     * 排在 `gps` 之前的来源名（调试注入器）。
     *
     * 与 [TrackPointFilter] 收同一个值：模拟器上 `gps`/`fused` 一直报同一个固定的错误坐标
     * （按“纬度,经度”写：A4 时是 `37.42,-122.08`，2026-12-12 这轮 AVD 是 `29.87,121.5499983`），
     * 不把注入器排在前面的话，蓝点会跟着那两条走、不跟注入的轨迹。
     */
    private val preferredProviders: List<String> = emptyList(),
) {

    /** 来源粘滞：谁在供数就听谁的，与采点策略共用同一份实现。 */
    private val sources = SourceStickiness(holdMillis, preferredProviders)

    /** 最近一次高可信度来源通过的时间（用于精度门限）。 */
    private var lastHighRankAt: Instant? = null

    /** 最近一次放行的时间；null 表示还没放行过任何点。 */
    private var lastAcceptedAt: Instant? = null

    /** 最近一次放行时的时间戳，用来丢重复与倒退的采样。 */
    private var lastAcceptedTimeUtc: Instant? = null

    /** 这颗采样该不该交给蓝点。 */
    fun accept(sample: LocationSample): Boolean {
        val now = sample.timeUtc

        // 同一个时间戳被两路 provider 各报一次（或系统时钟被改小）：只认先到的那颗
        lastAcceptedTimeUtc?.let { previous ->
            if (!now.isAfter(previous)) {
                return false
            }
        }

        // 先记“这个来源还活着”，再判该不该显示：被拒的采样同样证明它在供数，
        // 否则室内 gps 只报粗定位时会被误判成断供，让 fused 趁机接手（与采点策略同一口径）
        sources.observe(sample)

        val rank = SourceStickiness.rankOf(sample.provider)
        // 更好的来源正在供数：这颗不给蓝点。这里**不设**“沉默几秒就放行”的破例——破例必然意味着
        // 换源（更高优先级的来源仍在保持窗口内），那正是要压住的横跳。换源只由窗口到期触发。
        val outranked = !sources.isActive(sample.provider, now)
        // 只压“比 fused 更不可信”的来源：gps/fused 自己报的粗定位不该被自己的优先级挡掉
        val tooCoarse = rank < SourceStickiness.RANK_FUSED &&
            hasRecentHighRank(now) &&
            (sample.accuracyMeters ?: 0f) > maxAccuracyMeters

        if (outranked) {
            return false
        }
        // 精度太差的点比“蓝点停一下”更讨厌，所以它要多等一会儿才放行
        if (tooCoarse && !isSilentTooLong(now, coarseSilenceMillis)) {
            return false
        }

        if (rank >= SourceStickiness.RANK_FUSED) {
            lastHighRankAt = now
        }
        lastAcceptedAt = now
        lastAcceptedTimeUtc = now
        return true
    }

    /** 高可信度来源是否还“算在场”（用于判断要不要按精度筛低优先级点）。 */
    private fun hasRecentHighRank(now: Instant): Boolean {
        val last = lastHighRankAt ?: return false
        return !now.isAfter(last) || now.toEpochMilli() - last.toEpochMilli() <= highRankValidMillis
    }

    /** 已经很久没有点通过：这颗再差也要放行，否则蓝点会冻在原地。 */
    private fun isSilentTooLong(now: Instant, limitMillis: Long): Boolean {
        val last = lastAcceptedAt ?: return true
        return !now.isAfter(last) || now.toEpochMilli() - last.toEpochMilli() > limitMillis
    }

    companion object {
        /** 高可信度来源静默超过这个时长，就不再拿它当“在场”判断精度了。 */
        const val HIGH_RANK_VALID_MS = 60_000L

        /** 单颗精度差于这个值（米）的采样不驱动蓝点；记录侧不受影响。 */
        const val MAX_ACCURACY_METERS = 100f

        /**
         * 精度太差的那颗即使被压住，沉默超过这个时长也要放行。
         *
         * 比保持窗口（[SourceStickiness.DEFAULT_HOLD_MS]）更耐心：换源不值得为了一颗几百米的点
         * 去跳，但蓝点也不能一直没有点。
         */
        const val COARSE_SILENCE_MS = 30_000L
    }
}
