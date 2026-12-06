package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant

/**
 * 蓝点专用的“优选修正流”。
 *
 * 为什么需要它：记录侧要的是“忠实”，所以 `ProviderPlan` 把能用的 provider 全注册、谁先回调谁算，
 * 再由 `TrackPointFilter` 按跳变与精度决定落不落库。蓝点要的是“看起来稳”，吃的却是同一条合并流——
 * `gps`（1Hz、5~10 米、带速度朝向）与 `network`（几十米、无朝向）交替上来时，圆点在两个相近位置之间
 * 横跳、精度圈忽大忽小、朝向箭头时有时无。用户 2026-12-06 在小米14 上看到的就是这个。
 *
 * 这里只做一件事：在蓝点这一侧按 provider 优先级与精度把明显更差的点丢掉，上游注册逻辑一点不动。
 *
 * 三条边界，都是为了“不许把点全过滤光”：
 * - 从没见过高优先级来源（平板只有 `network`）时，不按精度筛，来什么用什么；
 * - 高优先级来源已经静默超过 [highRankValidMillis] 时，同样不再按精度筛；
 * - 连续 [maxSilenceMillis] 没有任何点通过时，当前这颗无论如何放行一次，蓝点不会冻住。
 *
 * 时间一律取采样自带的 `timeUtc`，不读系统时钟：采样流在测试里可以任意构造时间。
 */
class BestFixFilter(
    private val highRankHoldMillis: Long = HIGH_RANK_HOLD_MS,
    private val highRankValidMillis: Long = HIGH_RANK_VALID_MS,
    private val maxAccuracyMeters: Float = MAX_ACCURACY_METERS,
    private val maxSilenceMillis: Long = MAX_SILENCE_MS,
    private val coarseSilenceMillis: Long = COARSE_SILENCE_MS,
) {

    /** 最近一次高优先级来源通过的时间。 */
    private var lastHighRankAt: Instant? = null

    /** 最近一次放行的时间；null 表示还没放行过任何点。 */
    private var lastAcceptedAt: Instant? = null

    /** 最近一次放行时的时间戳，用来丢重复与倒退的采样。 */
    private var lastAcceptedTimeUtc: Instant? = null

    /** 这颗采样该不该交给蓝点。 */
    fun accept(sample: LocationSample): Boolean {
        val now = sample.timeUtc
        val rank = rankOf(sample.provider)

        // 同一个时间戳被两路 provider 各报一次（或系统时钟被改小）：只认先到的那颗
        lastAcceptedTimeUtc?.let { previous ->
            if (!now.isAfter(previous)) {
                return false
            }
        }

        val tooCoarse = rank < RANK_FUSED &&
            hasRecentHighRank(now) &&
            (sample.accuracyMeters ?: 0f) > maxAccuracyMeters
        // 只压 `network`：厂商自建 provider 的质量无从判断，压它可能把唯一可用的来源也压掉
        val outranked = rank == RANK_NETWORK && hasFreshHighRank(now)

        // 两条抑制各有一个“沉默多久就破例放行”的门限：精度太差的点比“蓝点停住”更讨厌，
        // 所以它要多等一会儿才放行
        if (outranked && !isSilentTooLong(now, maxSilenceMillis)) {
            return false
        }
        if (tooCoarse && !isSilentTooLong(now, coarseSilenceMillis)) {
            return false
        }

        if (rank >= RANK_FUSED) {
            lastHighRankAt = now
        }
        lastAcceptedAt = now
        lastAcceptedTimeUtc = now
        return true
    }

    /** [now] 之前 [highRankHoldMillis] 内有没有高优先级来源；有就压住低优先级的点。 */
    private fun hasFreshHighRank(now: Instant): Boolean {
        val last = lastHighRankAt ?: return false
        return !now.isAfter(last) || now.toEpochMilli() - last.toEpochMilli() <= highRankHoldMillis
    }

    /** 高优先级来源是否还“算在场”（用于判断要不要按精度筛低优先级点）。 */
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
        /** provider 名 → 优先级。数字越大越可信；`PREFERRED` 里没有的名字按 [RANK_OTHER] 算。 */
        fun rankOf(provider: String): Int = when (provider.lowercase()) {
            PROVIDER_GPS -> RANK_GPS
            PROVIDER_FUSED -> RANK_FUSED
            PROVIDER_NETWORK -> RANK_NETWORK
            else -> RANK_OTHER
        }

        const val PROVIDER_GPS = "gps"
        const val PROVIDER_FUSED = "fused"
        const val PROVIDER_NETWORK = "network"

        const val RANK_GPS = 3
        const val RANK_FUSED = 2
        const val RANK_OTHER = 1
        const val RANK_NETWORK = 0

        /** 高优先级来源刚来过的这段时间里，低优先级的点一律压住（见类注释）。 */
        const val HIGH_RANK_HOLD_MS = 15_000L

        /** 高优先级来源静默超过这个时长，就不再拿它当“在场”判断精度了。 */
        const val HIGH_RANK_VALID_MS = 60_000L

        /** 单颗精度差于这个值（米）的采样不驱动蓝点；记录侧不受影响。 */
        const val MAX_ACCURACY_METERS = 100f

        /** 连续这么久没有点通过，就无条件放行一颗。 */
        const val MAX_SILENCE_MS = 5_000L

        /** 精度太差的那颗即使被压住，沉默超过这个时长也要放行——但比 [MAX_SILENCE_MS] 更耐心。 */
        const val COARSE_SILENCE_MS = 30_000L
    }
}
