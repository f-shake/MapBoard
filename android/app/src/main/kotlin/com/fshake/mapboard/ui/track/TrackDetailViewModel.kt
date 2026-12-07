package com.fshake.mapboard.ui.track

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.repo.ExportTarget
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TrackExportResult
import com.fshake.mapboard.domain.repo.TrackLoadResult
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackShareResult
import com.fshake.mapboard.domain.track.ProfileAxis
import com.fshake.mapboard.domain.track.TrackColorScale
import com.fshake.mapboard.domain.track.TrackProfileBuilder
import com.fshake.mapboard.data.map.TrackPreviewFactory
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 轨迹详情页（独立 Activity）的只读 ViewModel。
 *
 * 与 `TrackViewModel` 分开是有意的：那边管的是“记录中”的状态机（前台服务、权限、叠加层），
 * 详情页只需要“把一条已结束的轨迹读出来摆好”，把两件事塞进一个 ViewModel 会互相牵连——
 * 详情页关掉一次不该碰任何记录状态。
 */
@HiltViewModel
class TrackDetailViewModel @Inject constructor(
    private val repository: TrackRepository,
    private val settings: SettingsRepository,
    private val previewFactory: TrackPreviewFactory,
    private val exporter: TrackPageExporter,
) : ViewModel() {

    private val profileBuilder = TrackProfileBuilder()

    private val _state = MutableStateFlow(TrackUiState())
    val state: StateFlow<TrackUiState> = _state.asStateFlow()

    private val _detail = MutableStateFlow<TrackDetailUi?>(null)

    /** 会话读不到（被删、库坏）：界面据此提示并退出，不要停在空白页。 */
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()
    val detail: StateFlow<TrackDetailUi?> = _detail.asStateFlow()

    private var geometry: PreviewGeometry? = null

    /** 页面要的预览几何（点 + 断点 + 速度色级）；还没读完时为 null。 */
    fun previewGeometry(): PreviewGeometry? = geometry

    fun pageExporter(): TrackPageExporter = exporter

    fun createPreviewSession() = previewFactory.create()

    /**
     * 读一条轨迹。失败只记日志并把页面留空：详情页没有“重试”按钮，回列表再进一次即可。
     */
    fun load(id: Long) {
        viewModelScope.launch {
            // 不用 runCatching：它会把 CancellationException 一起吞掉，页面销毁后协程还以为自己活着
            val session: TrackSession? = try {
                repository.list().firstOrNull { it.id == id }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "详情页读会话失败")
                null
            }
            val loaded = try {
                repository.load(id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "详情页读点失败")
                null
            }
            val points: List<TrackPoint> = (loaded as? TrackLoadResult.Loaded)?.geometry?.points.orEmpty()
            // 会话读不到就没得显示（回不到列表也没意义）；但只要会话在，**0/1 个点也照常出页面**：
            // 信息区仍然有效，图表区自己走空态，不要整页空白
            if (session == null) {
                Timber.w("详情页读不到会话：id=%d", id)
                _failed.value = true
                return@launch
            }
            // 平均速度按里程/时长重算：旧记录里 avgSpeedMps 常常是空的（页面会显示“—”）
            // 用 load() 重算过的统计：会话行里的 lastAccuracyMeters 恒为 null，页面“精度”会永远是横线
            val stored0 = (loaded as? TrackLoadResult.Loaded)?.geometry?.stats ?: session.stats
            val stats: TrackStats = stored0.let { stored ->
                if (stored.avgSpeedMps == null && stored.durationMillis > 0L) {
                    stored.copy(avgSpeedMps = stored.distanceMeters / (stored.durationMillis / 1000.0))
                } else {
                    stored
                }
            }
            // 剖面与预览几何都要扫全量点（两万点得几百毫秒）：放 Main 上算，首帧就卡在
            // “点还没处理完”上。这里造的只是纯数据，Esri 对象不在此构造，所以放后台安全。
            val (profile, preview) = withContext(Dispatchers.Default) {
                val built = profileBuilder.build(points)
                built to previewFrom(points, built)
            }
            geometry = preview
            val speedUnit: SpeedUnit = settings.settings.value.speedUnit
            // 只写页面真正读的字段（剖面、图表子状态、单位）：其余数字一律走 TrackDetailUi，
            // 写进来自个儿没人读，以后容易被误当成有效的展示来源
            _state.value = TrackUiState(
                chartProfile = profile,
                chart = profile?.let { TrackChartUi(axis = it.axis) },
                speedUnit = speedUnit,
            )
            _detail.value = TrackDetailUi(
                id = id,
                name = session.name,
                startedText = formatTrackTime(session.startedAtUtc.toEpochMilli()),
                endedText = session.endedAtUtc?.let { formatTrackTime(it.toEpochMilli()) },
                stats = stats,
                gpxBytes = session.gpxBytes,
                lastPoint = points.lastOrNull(),
                speedUnit = speedUnit,
            )
        }
    }

    fun selectAxis(axis: ProfileAxis) {
        _state.update { current ->
            val chart = current.chart ?: return@update current
            current.copy(chart = chart.copy(axis = axis))
        }
    }

    fun moveCursor(fraction: Float?) {
        _state.update { current ->
            val chart = current.chart ?: return@update current
            current.copy(chart = chart.copy(cursorFraction = fraction))
        }
    }

    /** 导出 GPX 到系统选择器给的 uri。 */
    fun export(id: Long, uri: String) {
        viewModelScope.launch {
            when (val result = repository.export(id, ExportTarget(uri))) {
                is TrackExportResult.Exported -> Unit
                is TrackExportResult.Failed -> Timber.w("导出 GPX 失败：%s", result.error.userMessage())
            }
        }
    }

    /** 分享 GPX：调用方拿到 uri 后自己发 `ACTION_SEND`。 */
    suspend fun share(id: Long): TrackShareResult = repository.share(id)

    /**
     * 预览几何：点、断点、每个点的速度色级。
     *
     * 色级从剖面样本按 `sourceIndex` 反查，缺口补 0 级（最慢）——剖面可能被降采样过，
     * 没被采到的点就用邻段的颜色，总比整条线一个颜色强。
     */
    private fun previewFrom(points: List<TrackPoint>, profile: com.fshake.mapboard.domain.track.TrackProfile?): PreviewGeometry {
        if (profile == null) {
            return PreviewGeometry(points.map { it.asGeoPoint() }, points.map { it.startsSegment }, emptyList())
        }
        val scale = profile.speedScale
        val colorScale = TrackColorScale()
        // -1 = 这点没被剖面采样到。**不能补 0 级**：0 是“最慢”的深蓝，降采样会漏掉大部分点，
        // 一补 0 整条线就成了蓝红交替的斑驳样子（用户 2026-12-07 指出）。改成前向填充：
        // 没采到的点沿用前一个点的色级，线才是连续的色带。
        val raw = IntArray(points.size) { -1 }
        profile.samples.forEach { sample ->
            val speedKmh = (sample.speedMps ?: 0.0) * 3.6
            val level = if (scale == null) 0 else colorScale.level(speedKmh, scale)
            if (sample.sourceIndex in raw.indices) {
                raw[sample.sourceIndex] = level
            }
        }
        val filled = forwardFillLevels(raw, fallback = 0)
        // 抖动会让两个点就换一次色，画出来是一串碎段（用户 2026-12-07 指出“斑斑驳驳”）：
        // 先对色级做窗口中值压掉抖动，再按 4 级归并（主地图的 TrackLayer 也是归并后再画）
        val filtered = medianLevels(filled, LEVEL_MEDIAN_RADIUS)
        return PreviewGeometry(
            points = points.map { it.asGeoPoint() },
            breaks = points.map { it.startsSegment },
            levels = mergeLevels(filtered, LEVEL_MERGE).toList(),
        )
    }

private val LEVEL_MEDIAN_RADIUS = 4
private val LEVEL_MERGE = 4

}
