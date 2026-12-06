package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackStats
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * GPX 文本的模板与格式化。
 *
 * 与现版（`MapBoard.Core` 的 `GpxSerializer`）保持结构兼容：无 `xmlns`、
 * `<gpx version="1.1" creator="地图画板">`、tab 缩进、`lon` 在 `lat` 前。
 * 三处刻意的差别：
 * 1. 时间戳一律 UTC。现版传的是 `LocalDateTime` 却带着字面 `Z`，+08:00 设备会偏 8 小时；
 * 2. 点级 `<extensions>` 只写**一层**。现版加载时把整个 `<extensions>` 当 key、写出时再包一层，
 *    于是出现 `<extensions><extensions>…</extensions></extensions>`；
 * 3. 扩展项只写有值的那些，四项全空时整段不写（不产出空元素）。
 *
 * 统计写在 `metadata/extensions` 里。位置不是随便挑的：`trkType` 的 `<extensions>` 必须排在
 * `<trkseg>` **之前**（`trkseg` 是最后一个可重复元素），写在 `</trkseg>` 之后既不合 GPX 1.1，
 * 本仓库的 `GpxParser` 与桌面端 `GpxSerializer` 也都只从 `metadata/extensions` 读
 * `distance`/`duration`——放在 trk 里等于写了一份没人能读的装饰。写 metadata 的前提是统计
 * 在开写之前就已知，而调用方本来就先定稿统计再写文件，所以这是一次顺序写。
 */
object GpxFormat {

    const val CREATOR: String = "地图画板"

    private const val TIME_PATTERN = "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"

    private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter
        .ofPattern(TIME_PATTERN, Locale.ROOT)
        .withZone(ZoneOffset.UTC)

    fun formatTime(instant: Instant): String = TIME_FORMAT.format(instant)

    /** `HH:MM:SS`，超过 24 小时继续累加（不折成天）。 */
    fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    fun header(name: String, startedAtUtc: Instant, stats: TrackStats): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"").append(escape(CREATOR)).append("\">\n")
        append("\t<metadata>\n")
        append("\t\t<name>").append(escape(name)).append("</name>\n")
        append("\t\t<time>").append(formatTime(startedAtUtc)).append("</time>\n")
        append("\t\t<extensions>\n")
        append("\t\t\t<distance>")
        append(String.format(Locale.ROOT, "%.1f", stats.distanceMeters))
        append("</distance>\n")
        append("\t\t\t<duration>").append(formatDuration(stats.durationMillis)).append("</duration>\n")
        append("\t\t\t<points>").append(stats.pointCount).append("</points>\n")
        append("\t\t</extensions>\n")
        append("\t</metadata>\n")
        append("\t<trk>\n")
        append("\t\t<trkseg>\n")
    }

    fun pointLine(point: TrackPoint): String = buildString {
        append("\t\t\t<trkpt lon=\"")
        append(String.format(Locale.ROOT, "%.7f", point.longitude))
        append("\" lat=\"")
        append(String.format(Locale.ROOT, "%.7f", point.latitude))
        append("\">\n")
        val altitude = point.altitudeMeters
        if (altitude != null) {
            append("\t\t\t\t<ele>")
            append(String.format(Locale.ROOT, "%.1f", altitude))
            append("</ele>\n")
        }
        append("\t\t\t\t<time>").append(formatTime(point.timeUtc)).append("</time>\n")
        val extensions = TrackGpxExtensions.entries(point)
        if (extensions.isNotEmpty()) {
            append("\t\t\t\t<extensions>\n")
            extensions.forEach { (key, value) ->
                append("\t\t\t\t\t<").append(key).append('>')
                append(value)
                append("</").append(key).append(">\n")
            }
            append("\t\t\t\t</extensions>\n")
        }
        append("\t\t\t</trkpt>\n")
    }

    fun footer(): String = buildString {
        append("\t\t</trkseg>\n")
        append("\t</trk>\n")
        append("</gpx>\n")
    }

    /**
     * 换段标记：`startsSegment` 的点前面必须断开 `trkseg`。
     *
     * 不断开就是把换来源/续记前后的两个点连成一条直线——几公里的假线，里程跟着虚增，
     * 重新导入也还原不了断段（导入只在多个 `trkseg` 之间置 `startsSegment`）。
     */
    fun segmentBreak(): String = "\t\t</trkseg>\n\t\t<trkseg>\n"

    /**
     * 这一颗点前面要不要断开 `<trkseg>`（A6 的 D5）。
     *
     * 两种断因都断段：
     * - **时间断档**（超过 [SEGMENT_GAP_MILLIS] 没有点）：人在那儿，只是没信号（地铁、隧道、
     *   地下车库）；
     * - **换定位来源**（[TrackPoint.startsSegment]）：两个坐标里有一个是错的。
     *
     * 图上怎么画由 A7 的决策 11 定：**两种断因都补一条浅灰虚线**（“这里确实断开了，但仍是同一趟”），
     * 不再按断因区分——早先这里写过“换来源不能画虚线”，那是 A6 时代的说法，已被决策 11 取代；
     * 唯一不画的情况是两点相距超过 500 km（那是坐标事故，不是同一趟的两截，画出来会横贯全屏）。
     *
     * 按“有没有点”判断而不是按“速度为零”判断：站着不动时轨迹仍然连续，语义上不该切段。
     */
    fun shouldBreakSegment(previous: TrackPoint, current: TrackPoint): Boolean {
        if (current.startsSegment) {
            return true
        }
        val gap = current.timeUtc.toEpochMilli() - previous.timeUtc.toEpochMilli()
        return gap > SEGMENT_GAP_MILLIS
    }

    /** 时间断档门限：与原版“超过5分钟算断连”一致。 */
    const val SEGMENT_GAP_MILLIS = 5 * 60 * 1000L

    /** 小文件（历史轨迹重存、单测）一次性拼出来；正式导出走流式写。 */
    fun document(name: String, startedAtUtc: Instant, points: List<TrackPoint>, stats: TrackStats): String =
        buildString {
            append(header(name, startedAtUtc, stats))
            points.forEachIndexed { index, point ->
                if (index > 0 && point.startsSegment) append(segmentBreak())
                append(pointLine(point))
            }
            append(footer())
        }

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
