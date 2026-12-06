package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.LocationSample
import java.time.Instant
import kotlin.math.max

/**
 * 采点策略：决定一个原始采样要不要落库。
 *
 * 为什么不是“固定 2 米 + 2 秒”就够：精度 30 米时，静止漂移很容易走出 5～10 米，
 * 按固定阈值全都会记下来，画出来是一条毛刺线。所以最小位移跟精度挂钩——
 * 精度越差，要求走得越远才算“真的动了”。
 *
 * 为什么“上一个点”要按 provider 分开记：D91 之后我们同时注册 fused/gps/network，
 * 同一时刻会有两个来源交替回调，彼此相距几公里。若共用一个锚点，每次切换都是一次
 * “瞬移”，过滤器会把所有点都判成漂移（设备实测：六分钟只记下 2 个点）。按来源各记
 * 各的锚点后，谁在真的移动，谁的点就能留下。
 *
 * **为什么还要“来源粘滞”**：只按 provider 分锚点还不够。三个来源都在真报位置时，
 * 各自都过得掉自己的门限，落库的点会天然交替（A、B、A、B……），而“换来源就要断段”
 * 会把**每一颗**点都标成分段起点——统计跳过每一次距离（里程恒为 0）、叠加层每段只有
 * 一个点（一条线都画不出来）。所以同一时刻只认一个来源：
 *
 * - 优先级 `gps` > `fused` > `network` > 其它；
 * - 高优先级来源还在供数（[providerHoldMs] 内有采样，**被拒的也算**）时，低优先级的
 *   采样一律不参与记录，只用来画蓝点；
 * - 高优先级来源断供超过 [providerHoldMs]，低优先级接手——这时才算一次真正的来源切换，
 *   标成新分段，把两个来源之间的差值排除在里程之外。
 *
 * 代价：优先来源精度变差时不会自动让位给更准的另一个来源（例如 gps 90 m、fused 8 m 时
 * 仍然记 gps）。这是刻意的——按精度动态换源会在两个都“合理”的来源之间来回跳，
 * 那正是本类要压住的问题；真遇到这种情况应当由 [maxAccuracyMeters] 把差来源整体挡掉。
 */
class TrackPointFilter(
    private val minIntervalMs: Long = 2_000L,
    private val minDistanceMeters: Double = 2.0,
    private val maxAccuracyMeters: Float = 100f,
    /**
     * 绝对兜底上限（米/秒）：超过它就一定是“坐标翻到地球另一面”了，直接丢。
     *
     * 350 m/s ≈ 1260 km/h，比任何民航客机都快一倍。**这里刻意不再有“按地面交通定”的上限**：
     * 用户会坐飞机记录轨迹（巡航约 250 m/s），固定 40 m/s 会让每一颗点都被判成跳变、
     * 整条轨迹几乎一颗点都记不下（2026-12-06 实测复盘）。
     * 真正的跳变判据是 [isImplausibleStep]：拿芯片自己报的速度做佐证。
     */
    private val absurdSpeedMps: Double = 350.0,
    private val stationaryWindow: Int = 5,
    private val stationarySpreadMeters: Double = 5.0,
    private val stationaryNetMeters: Double = 4.0,
    private val stationaryExitMeters: Double = 10.0,
    private val providerHoldMs: Long = 15_000L,
    /**
     * 优先于内置优先级的来源名，按给定顺序排在 `gps` 之前。
     *
     * 只有一个用途：调试注入器开的是一个自定义 test provider（`mapboard_debug`），内置
     * 优先级认不出它，会把它排到最后。模拟器上 `gps`/`fused` 一直报同一个加州坐标、
     * 每秒都在回调，于是注入的真实轨迹会被粘滞规则**永久饿死**——实测 100 秒 0 个点。
     * 真实设备上不存在这个 provider，传空列表即可。
     */
    private val preferredProviders: List<String> = emptyList(),
    /**
     * 来源策略。默认 [SourcePolicy.PREFER_BEST]（与 A4 行为一致）；
     * 打开设置里的“只用高精度来源”后换成 [SourcePolicy.HIGH_ACCURACY_ONLY]。
     */
    private val sourcePolicy: SourcePolicy = SourcePolicy.PREFER_BEST,
) {

    /** 每个来源各自的锚点。 */
    private val lastByProvider = mutableMapOf<String, LocationSample>()

    /** 每个来源最近一次上报的时刻；**被拒的采样也算**，它证明这个来源还活着。 */
    private val arrivalByProvider = mutableMapOf<String, Instant>()

    /** 最近接受的点，用来判“是不是在原地打转”。 */
    private val recent = ArrayDeque<LocationSample>()

    /** 停留锚点：一旦判定为停留，只有走出 [stationaryExitMeters] 才继续记。 */
    private var stationaryAnchor: LocationSample? = null

    /** 上一次接受的点来自哪个来源；用来告诉调用方“这里要重设距离基准”。 */
    private var lastAcceptedProvider: String? = null

    /** 整条会话最后接受的点，用来挡“来源之间差了几千公里”的假点。 */
    private var lastAccepted: LocationSample? = null

    /** 是否已经正式开了记录（见下方“第一颗点要确认”的说明）。 */
    private var sessionStarted = false

    /**
     * 上一次被接受那一步的速度（米/秒）。
     *
     * 用途：采样里没有芯片速度时（网络定位常见），拿它当“参考速度”判这一跳像不像跳变。
     * 飞机上它会一路涨到 250，骑车时是 6 左右——判据因此跟着场景走，而不是写死一个数。
     */
    private var lastStepSpeedMps: Double? = null

    fun offer(sample: LocationSample): TrackPointDecision {
        // 严格档：低精度来源连“还活着”都不记。若先写 arrival，network 会把自己抬成当前
        // 供数来源，把 gps 挤掉——那就成了“越严格越没点”的反效果。
        if (sourcePolicy == SourcePolicy.HIGH_ACCURACY_ONLY && !isHighAccuracy(sample.provider)) {
            return TrackPointDecision.rejected(RejectReason.LOW_ACCURACY_SOURCE)
        }

        // 先记“这个来源还活着”。放在精度判断之前是有意的：即使这颗采样因为太近、静止或
        // 精度被丢，它仍然证明优先来源在供数，低优先级的来源就不该趁机接手。反过来先判
        // 精度，室内 gps 连续只报粗定位超过 15 秒就会被误判成“断供”（2026-12-05 复核发现）。
        arrivalByProvider[sample.provider] = sample.timeUtc

        val accuracy = sample.accuracyMeters
        // 100 m 的定位对轨迹没有意义（大致位置、基站定位就这个量级），到界即丢。
        if (accuracy != null && accuracy >= maxAccuracyMeters) {
            return TrackPointDecision.rejected(RejectReason.INACCURATE)
        }

        val active = activeProvider(sample.timeUtc)
        if (active != null && active != sample.provider) {
            // 更好的来源正在供数：这颗只用来画蓝点，不参与记录，也不动它的锚点——
            // 断供后接手时，锚点还停在断供前的位置，第一颗会因“瞬移”被丢一次、
            // 顺手把锚点挪过来，于是正好在切换处留下一个干净的分段起点。
            return TrackPointDecision.rejected(RejectReason.INACTIVE_PROVIDER)
        }

        val previous = lastByProvider[sample.provider]
        if (previous != null) {
            val deltaMillis = sample.timeUtc.toEpochMilli() - previous.timeUtc.toEpochMilli()
            // 时间不单调：系统改过时间，或者同一来源回来的顺序乱了。整段不可信。日志见调用方。
            if (deltaMillis <= 0L) return TrackPointDecision.rejected(RejectReason.TIME_WENT_BACKWARDS)

            val distance = TrackMath.distanceMeters(
                previous.latitude,
                previous.longitude,
                sample.latitude,
                sample.longitude,
            )
            // 隐含速度离谱：不再用固定上限判，而是拿芯片速度（或上一步速度）做佐证。
            // 丢掉这一颗，但把锚点挪到新位置——否则之后每一颗相对旧锚点都还是“瞬移”。
            if (isImplausibleStep(distance, deltaMillis / 1000.0, sample)) {
                lastByProvider[sample.provider] = sample
                return TrackPointDecision.rejected(RejectReason.IMPLAUSIBLE_SPEED)
            }

            // 精度越差，要求走得越远才算“真的动了”。系数取 0.3 而不是 0.6：设备上实测
            // 精度 5 m、步行 1.4 m/s、2 秒一个点时，0.6 会把门槛抬到 3 m，慢走的点几乎全被
            // 丢掉（一步只有 2.8 m）。0.3 在精度 5 m 时回落到最小位移 2 m，精度 30 m 时是 9 m。
            val threshold = max(minDistanceMeters, (accuracy ?: 0f).toDouble() * ACCURACY_DISTANCE_FACTOR)
            // 静止补点（A6 的 D6）：一直不动时不能一颗都不记，否则停留段在 GPX 里成了几十分钟的
            // 空档，看起来和“进了室内没信号”一样。每 STATIC_TICK_MS 补一颗，里程几乎不增、时长照算。
            // 但精度差到 50 m 时补出来的点是“随机挪一格”：16 分钟能攒出一百多米的假路径
            // （2026-12-06 实测：餐馆坐着那段 109 m），所以这种精度的采样不配当补点。
            val sinceAccepted = lastAccepted?.let {
                sample.timeUtc.toEpochMilli() - it.timeUtc.toEpochMilli()
            } ?: Long.MAX_VALUE
            // 只有会话已经开起来（已经有接受过的点）才补静止点：否则一台“永远报同一个点”的来源
            // 会在 60 秒后凭空开出一段会话——静态来源不能启动记录这条守卫必须保住。
            val staticTick = lastAccepted != null &&
                distance < threshold &&
                sinceAccepted >= STATIC_TICK_MS &&
                (accuracy == null || accuracy <= STATIC_TICK_MAX_ACCURACY_METERS)
            if (distance < threshold && !staticTick) return TrackPointDecision.rejected(RejectReason.TOO_CLOSE)
            // 又近又密才丢：只按时间判断会把长时间停留的点全丢掉，看不出“在这停过”。
            if (deltaMillis < minIntervalMs && distance < 10.0) {
                return TrackPointDecision.rejected(RejectReason.TOO_CLOSE)
            }

            if (!staticTick && isStationary(sample)) return TrackPointDecision.rejected(RejectReason.STATIONARY)
        }

        // 整条会话的一致性：**另一个来源**报来的点若“相对上一个已接受的点”隐含速度超过人的
        // 极限，它就不是同一次出行的延续。为什么必须按物理上限而不是时间窗口：模拟器上
        // fused 一直报加州、gps 在杭州，注入结束 60 秒后那颗加州点就不再受“一分钟窗口”
        // 保护，直接被收进库里——实测留下两颗 37.42/-122.08 的点，打开这条轨迹时缩放被
        // 拉到整个世界。同一来源的远跳不在这里拦：那可能是隧道出口、也可能是一次真正的
        // 位置切换，交给下面“按分段收下”的路径。
        var jumpSegment = false
        var crossProviderJump = false
        val sessionLast = lastAccepted
        if (sessionLast != null && sample.provider != lastAcceptedProvider) {
            val deltaMillis = sample.timeUtc.toEpochMilli() - sessionLast.timeUtc.toEpochMilli()
            val distance = TrackMath.distanceMeters(
                sessionLast.latitude,
                sessionLast.longitude,
                sample.latitude,
                sample.longitude,
            )
            if (isImplausibleStep(distance, deltaMillis / 1000.0, sample)) {
                // 锚点仍要挪：否则这个来源之后每一颗相对旧锚点都还是“瞬移”
                lastByProvider[sample.provider] = sample
                return TrackPointDecision.rejected(RejectReason.IMPLAUSIBLE_SPEED)
            }
            // 换来源：统计一定跳过这一跳（两个来源的锚点不可比）；只有两点离得足够远时
            // 才在图上断线，靠得很近时硬断会在轨迹上留一个没有理由的洞（v4 的拆分）
            crossProviderJump = distance > sessionJumpLimitMeters(sample)
        } else if (sessionLast != null) {
            // 同一来源却离上一个已接受的点很远：收下，但标成新分段，统计跳过这一跳
            val distance = TrackMath.distanceMeters(
                sessionLast.latitude,
                sessionLast.longitude,
                sample.latitude,
                sample.longitude,
            )
            jumpSegment = distance > sessionJumpLimitMeters(sample)
        }

        lastByProvider[sample.provider] = sample
        // 第一颗点要“确认”过才落库：模拟器上 fused 会在记录开始时先报一个几千公里外的
        // 静态点，若直接收下，地图上会从那个点拉一条跨半球的线。规则是同一个来源必须
        // 连续两颗都通过检查（也就是真的在动）才正式开始。
        if (!sessionStarted) {
            if (previous == null) {
                return TrackPointDecision.rejected(RejectReason.NEEDS_CONFIRMATION)
            }
            sessionStarted = true
        }
        val providerChanged = lastAcceptedProvider != null && lastAcceptedProvider != sample.provider
        if (providerChanged || jumpSegment) {
            // 换来源：停留判定也要从头开始，否则拿另一个来源的锚点判“没动”
            recent.clear()
            stationaryAnchor = null
        }
        // 记下这一步的速度，供“没有芯片速度”的场景当参考速度用
        val previousAccepted = lastAccepted
        if (previousAccepted != null) {
            val seconds = (sample.timeUtc.toEpochMilli() - previousAccepted.timeUtc.toEpochMilli()) / 1000.0
            if (seconds > 0) {
                lastStepSpeedMps = TrackMath.distanceMeters(
                    previousAccepted.latitude,
                    previousAccepted.longitude,
                    sample.latitude,
                    sample.longitude,
                ) / seconds
            }
        }
        lastAcceptedProvider = sample.provider
        lastAccepted = sample
        stationaryAnchor?.let { if (!isInsideAnchor(sample)) stationaryAnchor = null }
        recent.addLast(sample)
        while (recent.size > stationaryWindow) recent.removeFirst()
        return TrackPointDecision(
            accepted = true,
            skipDistance = providerChanged || jumpSegment,
            breakLine = jumpSegment || crossProviderJump,
        )
    }

    /** 只看要不要落库，不看来源变化（单测与简单调用方用）。 */
    fun accept(sample: LocationSample): Boolean = offer(sample).accepted

    /**
     * 这一跳像不像“坐标跳变”（而不是人/车/飞机真的在移动）。
     *
     * 判据按可靠性排序，逐条兜底：
     * 1. 荒谬上限：隐含速度超过 [absurdSpeedMps] 一定是坐标翻了（只防“地球另一面”那种）；
     * 2. 芯片速度佐证：采样自带 `speedMps` 时，隐含速度要超过 `max(芯片速度×3, 芯片速度+25 m/s)`
     *    才判跳变。骑车 7 m/s 时阈值 32 m/s（拦得住实测那个 37.8 的坏点：它报的速度是 0），
     *    飞机 250 m/s 时阈值 750 m/s（正常巡航不会误杀）；
     * 3. 没有芯片速度时只留一道**宽松**兜底（参考上一步速度 ×8 / +60 m/s）：隧道出口、换位置
     *    那种“真的瞬移”本来就该被收下（由远跳规则去断线），紧判据会误杀；
     * 4. 连参考速度都没有（会话刚开始）就不判跳变——没证据时宁可先收下。
     *
     * 为什么不能用固定上限（例如 40 m/s）：用户会坐飞机记录轨迹，巡航 250 m/s 时每一颗点都会
     * 超限、每颗都被丢，整条轨迹几乎记不下点；而这条规则对“骑电瓶车时突然跳 151 m”的坏点又
     * 太松。同一个数字同时要覆盖两种场景是不可能的，只能让判据跟着实测信号走。
     */
    private fun isImplausibleStep(distance: Double, seconds: Double, sample: LocationSample): Boolean {
        val implied = distance / seconds.coerceAtLeast(MIN_STEP_SECONDS)
        if (implied > absurdSpeedMps) {
            return true
        }
        val reported = sample.speedMps?.takeIf { it.isFinite() && it >= 0.0 }
        if (reported != null) {
            // 芯片自己报了速度：以它为基准，宽容度可以很小（实测那个坏点：报 0、隐含 37.8）
            return implied > maxOf(reported * SPEED_TOLERANCE, reported + SPEED_MARGIN_MPS)
        }
        val reference = lastStepSpeedMps
        if (reference != null && reference > 0.0) {
            // 没有芯片速度：只能拿上一步当参考，宽容度必须放大——隧道出口、换位置这类
            // “真的瞬移”本来就该被收下（交给远跳规则去断线），不能用紧判据误杀
            return implied > maxOf(reference * LOOSE_SPEED_TOLERANCE, reference + LOOSE_SPEED_MARGIN_MPS)
        }
        return false
    }

    /**
     * 同一会话内“这一跳算不算换了一段”的门槛（米）：`max(200 m, 参考速度 × 30 秒)`。
     *
     * 固定 1 km 的写法在飞机上每 4 秒就会触发一次，把整条轨迹切成无数段、里程全被跳过。
     * 30 秒是按“断档多久之后连线没有意义”定的：飞机上 7.5 km、徒步时回到 200 m 下限。
     */
    private fun sessionJumpLimitMeters(sample: LocationSample): Double {
        val reference = maxOf(
            sample.speedMps?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
            lastStepSpeedMps ?: 0.0,
        )
        return maxOf(SESSION_JUMP_FLOOR_M, reference * SESSION_JUMP_SECONDS)
    }

    /** 清空历史，开始新会话时用。 */
    fun reset() {
        lastByProvider.clear()
        arrivalByProvider.clear()
        recent.clear()
        stationaryAnchor = null
        lastAcceptedProvider = null
        lastAccepted = null
        sessionStarted = false
        lastStepSpeedMps = null
    }

    /**
     * 当前该由哪个来源供数。
     *
     * 只在 [providerHoldMs] 内有上报的来源里挑，取优先级最高的那个。全部断供时返回
     * `null`（调用方放行——此时没有“更好的来源”可选，谁来都得接）。
     */
    private fun activeProvider(now: Instant): String? {
        val oldest = now.toEpochMilli() - providerHoldMs
        return arrivalByProvider.entries
            .filter { it.value.toEpochMilli() >= oldest }
            .minByOrNull { priorityOf(it.key) }
            ?.key
    }

    /** 严格档下算不算“高精度来源”：`gps`/`fused`，以及调用方指定的调试注入器。 */
    private fun isHighAccuracy(provider: String): Boolean {
        val name = provider.lowercase()
        if (name == PROVIDER_GPS || name == PROVIDER_FUSED) return true
        return preferredProviders.any { it.equals(name, ignoreCase = true) }
    }

    /** 越小越优先。名单外的来源排在最后（不认识的一律当兜底）。 */
    private fun priorityOf(provider: String): Int {
        val name = provider.lowercase()
        // 先看调用方指定的优先名单（调试注入器），再落到内置优先级
        val preferred = preferredProviders.indexOfFirst { it.equals(name, ignoreCase = true) }
        if (preferred >= 0) return preferred
        val offset = preferredProviders.size
        return offset + when (name) {
            PROVIDER_GPS -> 0
            PROVIDER_FUSED -> 1
            PROVIDER_NETWORK -> 2
            else -> 3
        }
    }

    /**
     * 停留判定：最近 [stationaryWindow] 个点彼此相距不超过 [stationarySpreadMeters]，
     * **并且**首尾的净位移小于 [stationaryNetMeters]，才算“在原地”。
     *
     * 为什么还看净位移：只看包围范围会把慢走误判成停留——1.2 m/s 走 5 个点只挪 9.6 m，
     * 而它们的重心最大距离约 4.8 m，正好落在 5 m 的范围内，于是每五个点被吞掉一两颗
     * （模拟轨迹实测：注入 164 点只落库 140 点）。加上净位移以后，走路有方向性、停留没有。
     *
     * 之后只有走出锚点 [stationaryExitMeters] 才重新记点，否则长期停留会留下一长串
     * 原地打转的点。
     */
    private fun isStationary(sample: LocationSample): Boolean {
        val anchor = stationaryAnchor
        if (anchor != null) return isInsideAnchor(sample)
        if (recent.size < stationaryWindow) return false
        val centroidLat = recent.sumOf { it.latitude } / recent.size
        val centroidLon = recent.sumOf { it.longitude } / recent.size
        val spread = recent.maxOf {
            TrackMath.distanceMeters(centroidLat, centroidLon, it.latitude, it.longitude)
        }
        if (spread > stationarySpreadMeters) return false
        val first = recent.first()
        val net = TrackMath.distanceMeters(first.latitude, first.longitude, sample.latitude, sample.longitude)
        if (net >= stationaryNetMeters) return false
        stationaryAnchor = LocationSample(
            latitude = centroidLat,
            longitude = centroidLon,
            altitudeMeters = null,
            accuracyMeters = null,
            speedMps = 0.0,
            bearingDegrees = null,
            timeUtc = sample.timeUtc,
            provider = sample.provider,
        )
        return true
    }

    private fun isInsideAnchor(sample: LocationSample): Boolean {
        val anchor = stationaryAnchor ?: return false
        val distance = TrackMath.distanceMeters(
            anchor.latitude,
            anchor.longitude,
            sample.latitude,
            sample.longitude,
        )
        return distance < stationaryExitMeters
    }

    private companion object {
        /** 精度到最小位移的换算系数：精度 10 m 时要求走 3 m，30 m 时要求 9 m。 */
        const val ACCURACY_DISTANCE_FACTOR = 0.3

        /** 静止补点的间隔：有定位但没位移时，至少每这么久记一颗（A6 的 D6）。 */
        const val STATIC_TICK_MS = 60_000L

        /** 静止补点要求的精度上限：再差就是“随机挪一格”，补出来的点只会画出一团毛刺。 */
        const val STATIC_TICK_MAX_ACCURACY_METERS = 50f

        /** 跳变判据的宽容系数：隐含速度超过参考速度的这么多倍才算“不像真的在动”。 */
        const val SPEED_TOLERANCE = 3.0

        /** 跳变判据的绝对余量（米/秒）：低速场景下倍数没有意义，用余量兜底。 */
        const val SPEED_MARGIN_MPS = 25.0

        /** 没有芯片速度时的宽容系数：只当“宽松兜底”，别误杀隧道出口那种真实跳变。 */
        const val LOOSE_SPEED_TOLERANCE = 8.0

        /** 没有芯片速度时的绝对余量（米/秒）。 */
        const val LOOSE_SPEED_MARGIN_MPS = 60.0

        /** 算速度时的时间下限（秒）：两颗点时间戳几乎相同时，避免除出天文数字。 */
        const val MIN_STEP_SECONDS = 0.5

        /** “这一跳算换了一段”的地面下限（米）：徒步/骑行时不该因为走了 300 m 就断成两段。 */
        const val SESSION_JUMP_FLOOR_M = 200.0

        /** 远跳判据的时间尺度（秒）：参考速度 × 这个时间，才算“连线没有意义那么远”。 */
        const val SESSION_JUMP_SECONDS = 30.0

        const val PROVIDER_GPS = "gps"
        const val PROVIDER_FUSED = "fused"
        const val PROVIDER_NETWORK = "network"
    }
}

/** 一颗采样被丢掉的原因。用于统计与日志：现场排查“这段为什么没有点”只能靠它。 */
enum class RejectReason {
    /** 精度太差（≥ `maxAccuracyMeters`）。 */
    INACCURATE,

    /** 严格档拒绝：来源是 `network`（基站/Wi-Fi 定位），精度量级不够记录用。 */
    LOW_ACCURACY_SOURCE,

    /** 这个来源不是当前供数的来源（更好的来源还活着）。 */
    INACTIVE_PROVIDER,

    /** 时间戳不递增：系统改过时间或回调乱序。 */
    TIME_WENT_BACKWARDS,

    /** 相对同来源上一点隐含速度超过人的极限：坐标跳变。 */
    IMPLAUSIBLE_SPEED,

    /** 位移不足（含“又近又密”）。 */
    TOO_CLOSE,

    /** 判定在原地停留。 */
    STATIONARY,

    /** 会话刚开始，这颗是“确认点”，还没正式落库。 */
    NEEDS_CONFIRMATION,
}

/**
 * 采点策略的“来源档”。
 *
 * 两档而不是三档：用户只提了“只用高精度来源”这一个开关，做三档（gps-only / gps+fused / 全开）
 * 会让设置页承担解释成本，而真正常用的是两端。
 */
enum class SourcePolicy {
    /** 三路定位都参与，按 `gps > fused > network` 粘滞选一个（默认，A4 行为）。 */
    PREFER_BEST,

    /**
     * 只接受 `gps` / `fused`（以及调试注入器）的采样。
     *
     * `network` 的采样只用来画蓝点，不落库；只在 network 可用时这次记录不会产点，
     * 界面显示“等待定位…”。适合“宁可没有轨迹，也不要一条漂移线”的场合。
     */
    HIGH_ACCURACY_ONLY,
}

/**
 * 一颗采样的判定结果。
 *
 * 两个标记分开（A5 v4）：
 * - [skipDistance]：换来源时为真——两个来源的锚点不可比，这一跳不是走出来的里程；
 * - [breakLine]：两点确实隔着一次不可信的跳跃（换来源且相距很远、或同来源远跳）时为真，
 *   GPX 断段与叠加层断线看它。
 *
 * 换来源但两点靠得很近时，只跳距离、不断线：以前一刀切断段，轨迹上会多出没有理由的洞。
 */
data class TrackPointDecision(
    val accepted: Boolean,
    val skipDistance: Boolean = false,
    val breakLine: Boolean = false,
    val rejectedBecause: RejectReason? = null,
) {
    companion object {
        fun rejected(reason: RejectReason) = TrackPointDecision(accepted = false, rejectedBecause = reason)
    }
}
