package com.fshake.mapboard.data.track

import android.content.Context
import androidx.core.net.toUri
import com.fshake.mapboard.contract.gpx.GpxParser
import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.track.GpxFormat
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.TrackImportResult
import com.fshake.mapboard.domain.repo.TrackStore
import com.fshake.mapboard.domain.track.TrackStatsAccumulator
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import timber.log.Timber

/**
 * 把系统文件选择器给的 GPX 变成一条**历史会话**。
 *
 * 为什么落到库里而不是只当临时叠加画一遍：从别的 App 拿到的 GPX 通常正是用户要留着的
 * 那条轨迹，画一次、退出就没了等于白导。入库之后它和自记的轨迹完全一样，可以导出、分享、
 * 删除，也可能被多条一起显示。
 *
 * 只取第一条 `trk` 的全部 `trkseg`：本仓库的 GPX 是单轨的（A4 的写出格式），外部文件
 * 即使有多条轨，多条轨会变成“一条轨迹的多个分段”（分段之间不连线，不会出现假线）。
 * 点级 `<extensions>` 里的精度/速度/气压**会**回填（A7.3 第 4 条，见 [GpxPointExtensions]）：
 * 那是我们自己写出去的附加信息，不回填的话气泡里“速度”“精度”永远是横线。
 */
@Singleton
class GpxTrackImporter @Inject constructor(
    private val store: TrackStore,
    private val paths: TrackPaths,
    private val writer: GpxFileWriter,
    @ApplicationContext private val context: Context,
) {

    suspend fun import(uri: String): TrackImportResult {
        val document = try {
            context.contentResolver.openInputStream(uri.toUri())?.use { stream ->
                GpxParser.parse(stream)
            } ?: return TrackImportResult.Failed(TrackError.LoadFailed("无法打开选中的文件"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "GPX 解析失败：%s", uri)
            return TrackImportResult.Failed(TrackError.LoadFailed(e.message ?: "文件不是有效的 GPX"))
        }

        val track = document.tracks.firstOrNull()
        val segments = track?.segments.orEmpty().filter { it.points.isNotEmpty() }
        if (segments.isEmpty()) {
            return TrackImportResult.Failed(TrackError.LoadFailed("文件里没有轨迹点"))
        }

        val now = Instant.now()
        // 没有时间的点按 2 秒递推（与记录时的采样节奏一致）：统计要靠时间算速度，
        // 全给同一个时刻会让速度恒为 null，平均/最大速度永远是空的
        var cursor = segments.first().points.first().time ?: now
        val points = ArrayList<TrackPoint>()
        var previousTime: Instant? = null
        segments.forEachIndexed { segmentIndex, segment ->
            segment.points.forEachIndexed { pointIndex, gpxPoint ->
                val time = gpxPoint.time ?: cursor.plusSeconds(DEFAULT_STEP_SECONDS)
                cursor = time
                // 段与段之间不能连线：外部文件的多个 trkseg 往往隔得很远（换了一天的记录）。
                // 同一段里的时间断档同样要断（A6 的 D10）：录制侧按 5 分钟切段，导入侧若不切，
                // 同一份数据“录的”和“导回来的”会长得不一样，中间拉出一条假线。
                val gapFromPrevious = previousTime?.let {
                    time.toEpochMilli() - it.toEpochMilli() > GpxFormat.SEGMENT_GAP_MILLIS
                } ?: false
                // 点级 extensions：精度/速度/气压（A7.3 第 4 条）。以前这里写死 null，
                // 于是导入的轨迹“没有速度、没有精度”，而着色却用位移补算速度。
                val extensions = GpxPointExtensions.parse(gpxPoint.extensionsXml)
                points += TrackPoint(
                    seq = points.size + 1,
                    latitude = gpxPoint.latitude,
                    longitude = gpxPoint.longitude,
                    altitudeMeters = gpxPoint.elevation,
                    accuracyMeters = extensions.accuracyMeters,
                    speedMps = extensions.speedMps,
                    timeUtc = time,
                    startsSegment = (segmentIndex > 0 && pointIndex == 0) || gapFromPrevious,
                    verticalAccuracyMeters = extensions.verticalAccuracyMeters,
                    pressureHpa = extensions.pressureHpa,
                    pressureDeltaMeters = extensions.pressureDeltaMeters,
                )
                previousTime = time
            }
        }
        if (points.size < MIN_POINTS) {
            return TrackImportResult.Failed(TrackError.NothingRecorded)
        }

        val startedAtUtc = points.first().timeUtc
        val endedAtUtc = points.last().timeUtc
        val name = try {
            paths.uniqueName(paths.newName(startedAtUtc, ZoneId.systemDefault()), store.sessionNames())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return TrackImportResult.Failed(TrackError.DatabaseFailed(e.message.orEmpty()))
        }

        val sessionId = try {
            store.createSession(name, startedAtUtc)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return TrackImportResult.Failed(TrackError.DatabaseFailed(e.message.orEmpty()))
        }

        var stats = com.fshake.mapboard.domain.model.TrackStats.Empty
        try {
            val accumulator = TrackStatsAccumulator(startedAtUtc)
            // 一次事务写完整批：逐点 append 就是逐点提交，一条上万点的外部 GPX 会提交上万次
            store.appendPoints(sessionId, points)
            points.forEach { point -> stats = accumulator.add(point) }
            store.finishSession(sessionId, endedAtUtc, stats)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 半途失败时留一条“已完成、点不全”的会话比留一条 recording 更安全：
            // recording 会挡住下一次开始记录（LeftoverExists）
            runCatching { store.finishSession(sessionId, endedAtUtc, stats) }
            return TrackImportResult.Failed(TrackError.DatabaseFailed(e.message.orEmpty()))
        }

        var session = TrackSession(
            id = sessionId,
            name = name,
            startedAtUtc = startedAtUtc,
            endedAtUtc = endedAtUtc,
            status = TrackStatus.COMPLETED,
            stats = stats,
            gpxFile = null,
        )
        // 私有 GPX 也写一份：列表里的“大小”、导出、分享都靠它，不能让导入的轨迹
        // 成为“只能看不能拿走”的特殊行
        try {
            val file = writer.write(session, points, stats)
            store.attachGpxFile(sessionId, file.name, Instant.now())
            session = session.copy(gpxFile = file.name)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 文件写不出来不影响“轨迹已经在库里”，列表会显示“未生成文件”并给重试入口
            Timber.w(e, "导入的轨迹写 GPX 失败：%s", name)
        }

        return TrackImportResult.Imported(
            sessionId = session.id,
            name = session.name,
            pointCount = points.size,
        )
    }

    private companion object {
        /** 少于两颗点连不成轨迹（与记录、导出的口径一致）。 */
        const val MIN_POINTS = 2

        /** 外部 GPX 缺时间戳时的递推步长（秒）。 */
        const val DEFAULT_STEP_SECONDS = 2L
    }
}
