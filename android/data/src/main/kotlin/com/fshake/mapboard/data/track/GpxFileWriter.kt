package com.fshake.mapboard.data.track

import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.track.GpxFormat
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 把一条会话的点顺序写成 GPX 文本：要么落到私有文件（停止收尾），要么直接写进调用方给的流（导出）。
 *
 * 私有文件走“写临时文件 → `flush` + `fd.sync` → 改名”：停止记录时如果直接写目标文件，
 * 进程在写一半被杀会留下一个能被解析器读进去的半截 GPX；先写临时文件，磁盘同步之后再
 * 一次性改名，最坏情况也只是留下可以清理的 `.tmp`，不会伪装成“已完成”。改名优先直接覆盖
 * （Linux 的 rename 对已存在的目标是原子替换），只有目标不是普通文件时才退回“先删再改名”。
 *
 * **导出不碰 `tracks/` 目录**：早先的实现是“没有私有文件就现生成一份再复制”，而那条路径写
 * 的正是定稿文件名——记录中导出会把半截数据落成会话的私有文件，之后（崩溃重开、再导出）
 * 它又被当成定稿复制出去，导出“成功”但静默少了后半段。现在导出直接写流，磁盘上不产生任何
 * 中间产物。
 *
 * 不做逐点追加：会话定稿后点集不再变化，全量顺序写比多次追加简单，也避免追加到一半的
 * 时间和编码问题。调用方负责在写失败时保留会话（记录已经在库里），只把文件标记为未生成。
 */
@Singleton
class GpxFileWriter @Inject constructor(
    private val paths: TrackPaths,
    private val dispatchers: AppDispatchers,
) {

    /**
     * 串行化“写私有文件”。
     *
     * 导出走 [writeTo] 不参与；但停止收尾（`stop`/`retryGpx`/`finishLeftover`）与别的入口
     * 可能同时给同一条会话写文件。`TrackPaths.temporaryFile` 的唯一后缀救不了开写前那次
     * “清理残留临时文件”——它会删掉另一个写者**正在写**的临时文件，让对方的改名失败、
     * 收尾被判成“GPX 生成失败”。加锁以后同一进程内不会有两个写者同时在 tracks/ 里。
     */
    private val writeMutex = Mutex()

    /**
     * 把 [points] 顺序写成 [session] 对应的私有 GPX，返回写好的文件；失败抛 [IOException]。
     *
     * 不做任何过滤或排序：调用方传进来的就是从库里按 `seq` 读出的定稿序列，
     * 重排会让文件顺序与界面上的轨迹不一致。
     */
    suspend fun write(session: TrackSession, points: List<TrackPoint>, stats: TrackStats): File =
        writeMutex.withLock {
            // 兜底：少于两个点连不成轨迹，写出来只会是一份 0~1 个 <trkpt> 的空文件。
            // 调用方本应先挡（`MIN_POINTS_FOR_GPX`），这里再挡一次，保证任何路径都写不出空 GPX。
            require(points.size >= MIN_POINTS) { "少于 $MIN_POINTS 个点不生成 GPX" }
            withContext(dispatchers.io) {
                if (!paths.ensureTracksDir()) {
                    throw IOException("无法创建轨迹目录：${paths.tracksDir.absolutePath}")
                }
                val target = paths.gpxFile(session.name)
                val temporary = paths.temporaryFile(session.name)
                // 上次写到一半被杀会留下别的临时文件（名字里带唯一序列，谁也认不出是谁的）；
                // 同一条会话开写之前先把这些残留清掉，否则它们只会一直攒在 tracks/ 里。
                // 加锁保证了这里删不到“正在写”的文件。
                paths.tracksDir.listFiles { file ->
                    file.isFile && file.name.startsWith("${session.name}${TrackPaths.GPX_SUFFIX}.") &&
                        file.name.endsWith(TrackPaths.TEMPORARY_SUFFIX)
                }?.forEach { stale -> if (!stale.delete()) Timber.w("清理残留临时文件失败：%s", stale.name) }
                try {
                    FileOutputStream(temporary).use { output ->
                        writeDocument(output, session, points, stats)
                        // 先落到磁盘再改名：只有确认数据在介质上，改名后的文件才敢当作“已完成”
                        output.fd.sync()
                    }
                    if (!temporary.renameTo(target)) {
                        // rename 失败通常意味着目标不是普通文件（目录、被占用），这时先删再改名
                        if (!target.delete() || !temporary.renameTo(target)) {
                            throw IOException("无法把临时文件改名为：${target.name}")
                        }
                    }
                    target
                } catch (e: CancellationException) {
                    // 取消不是“写失败”：透传出去，别让调用方把收尾写在半路当成磁盘问题
                    temporary.delete()
                    throw e
                } catch (e: Exception) {
                    // 任何失败都不能留下临时文件：下次启动时它既不会被当作 GPX，也没有机会被复用
                    temporary.delete()
                    if (e is IOException) throw e
                    throw IOException(e.message ?: e.javaClass.simpleName, e)
                }
            }
        }

    /**
     * 把 GPX 直接写进 [sink]（导出用），不产生任何文件。
     *
     * 失败的异常原样抛给调用方去映射成 `TrackExportResult.Failed`；流由调用方关闭。
     */
    suspend fun writeTo(
        sink: OutputStream,
        session: TrackSession,
        points: List<TrackPoint>,
        stats: TrackStats,
    ): Unit = withContext(dispatchers.io) {
        writeDocument(sink, session, points, stats)
    }

    /** 头部 → 逐点 → 尾部的顺序写；统计写在 `metadata/extensions`，所以必须先定稿统计。 */
    private fun writeDocument(
        sink: OutputStream,
        session: TrackSession,
        points: List<TrackPoint>,
        stats: TrackStats,
    ) {
        val writer = BufferedWriter(OutputStreamWriter(sink, StandardCharsets.UTF_8))
        writer.write(GpxFormat.header(session.name, session.startedAtUtc, stats))
        points.forEachIndexed { index, point ->
            // 断段有两种：换来源（假点）与时间断档（地铁/隧道），判据在 GpxFormat 里
            if (index > 0 && GpxFormat.shouldBreakSegment(points[index - 1], point)) {
                writer.write(GpxFormat.segmentBreak())
            }
            writer.write(GpxFormat.pointLine(point))
        }
        writer.write(GpxFormat.footer())
        writer.flush()
    }
}
/** 一条轨迹至少两个点才能连成线；与仓储里的 `MIN_POINTS_FOR_GPX` 同口径。 */
private const val MIN_POINTS = 2
