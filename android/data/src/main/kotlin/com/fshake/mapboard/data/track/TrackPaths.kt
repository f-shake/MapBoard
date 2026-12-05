package com.fshake.mapboard.data.track

import com.fshake.mapboard.domain.track.TrackSql
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 轨迹目录与文件命名。
 *
 * 只算路径、不碰 Android：JVM 单测可以直接给临时目录，设备上的
 * `files/tracks` 由 [ensureTracksDir] 在第一次读写前建好。
 *
 * 计划中的目录结构（库与 GPX 放一起，便于整体导出和排查）：
 * ```
 * tracks/
 * ├── tracks.db
 * ├── 20261205-143012.gpx
 * └── 20261205-143012.gpx.tmp
 * ```
 */
class TrackPaths(filesRoot: File) {

    /** 轨迹根目录。 */
    val tracksDir: File = File(filesRoot, TRACKS_DIR)

    /**
     * 库文件在轨迹目录下的约定位置。
     *
     * 与 GPX 同目录是刻意的：一次 `run-as` 就能把库和文件一起拷出来对账，诊断页的
     * “轨迹库大小”读的也是这个文件（见 [TrackDb]）。
     */
    val databaseFile: File = File(tracksDir, TrackSql.DB_NAME)

    /** 最终要交付给用户的 GPX。 */
    fun gpxFile(name: String): File = File(tracksDir, "$name$GPX_SUFFIX")

    /**
     * 写文件时的临时名。
     *
     * 先写它、fsync、再改名：中途被杀不会留下一个“看起来完整”的半截 GPX。
     * 名字里带一段唯一后缀——导出与停止收尾可能同时给同一条会话写文件（导出不拿会话锁），
     * 共用一个临时名会让两个写者往同一个 inode 上写，目标文件被截断或交错。
     */
    fun temporaryFile(name: String): File =
        File(tracksDir, "$name$GPX_SUFFIX.${System.nanoTime()}$TEMPORARY_SUFFIX")

    /**
     * 用开始记录的时刻生成文件名基名。
     *
     * 文件名给人看，所以按设备本地时区格式化；库里与 GPX 里的时间戳仍是 UTC。
     * 同一秒内开始两次会得到同名，由 [uniqueName] 加后缀区分。
     */
    fun newName(nowUtc: Instant, zone: ZoneId): String =
        NAME_FORMATTER.withZone(zone).format(nowUtc)

    /**
     * 在已有名字里挑一个不冲突的。
     *
     * 不覆盖别人的会话：`20261205-143012` 已存在时依次试 `-2`、`-3`，直到空位。
     */
    fun uniqueName(desired: String, existing: Set<String>): String {
        if (desired !in existing) return desired
        var suffix = 2
        while ("$desired-$suffix" in existing) suffix++
        return "$desired-$suffix"
    }

    /**
     * 建轨迹目录；返回是否就位。
     *
     * 幂等：目录已存在时 `mkdirs` 返回 false，但 `isDirectory` 为真，仍算成功。
     * 失败（例如磁盘满）不在这里抛，由调用方决定怎么提示。
     */
    fun ensureTracksDir(): Boolean {
        tracksDir.mkdirs()
        return tracksDir.isDirectory
    }

    companion object {
        const val TRACKS_DIR: String = "tracks"
        const val GPX_SUFFIX: String = ".gpx"

        /** 临时文件的后半段后缀；前面还会拼上 GPX 后缀与一段唯一序列。 */
        const val TEMPORARY_SUFFIX: String = ".tmp"

        /** 文件名给人看，用本地时间；formatter 线程安全，可以复用。 */
        private val NAME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }
}
