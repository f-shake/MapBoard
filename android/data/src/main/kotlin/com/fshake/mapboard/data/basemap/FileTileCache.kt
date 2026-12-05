package com.fshake.mapboard.data.basemap

import com.fshake.mapboard.domain.repo.TileCacheStats
import com.fshake.mapboard.domain.tiles.CachedTile
import com.fshake.mapboard.domain.tiles.TileCachePolicy
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import timber.log.Timber

/**
 * 瓦片缓存：一个瓦片一个文件，`tiles/<sourceId>/<z>/<x>/<y>`。
 *
 * 为什么不是 SQLite（现版做法）：瓦片是一次性数据，文件树 + 目录遍历就够用，
 * 清理和统计都更直观，也不需要为了缓存引一套数据库。
 *
 * 三件事必须成立：
 * 1. **写入原子**：先写同目录临时文件再改名。直接写最终路径时，进程被系统在中途杀掉
 *    会留下半张图，而 [read] 只看文件在不在，于是那一格瓦片会长期空白。
 * 2. **上限真的执行**：每写 [EVICT_EVERY_WRITES] 张做一次 LRU 驱逐，
 *    [limitBytes] 由 `BasemapRepositoryImpl.applyCurrent` 按 `MapSettings.tileCacheLimitMb` 设。
 * 3. **命中刷新时间戳**：[TileCachePolicy] 按 `lastModified` 做 LRU，不刷新就成了 FIFO。
 */
class FileTileCache(
    private val root: File,
    /** 每写这么多张瓦片做一次 LRU 驱逐。单测传 1，生产保持默认值。 */
    private val evictEveryWrites: Int = EVICT_EVERY_WRITES,
) {

    /** 缓存上限（字节）。≤ 0 表示不限制（只在测试与“关缓存”路径出现）。 */
    @Volatile
    var limitBytes: Long = 0L

    private val writesSinceEvict = AtomicInteger(0)

    fun pathFor(sourceId: String, z: Int, x: Int, y: Int): File {
        require(z >= 0 && x >= 0 && y >= 0) { "瓦片坐标不能为负：$z/$x/$y" }
        return File(File(File(File(root, sanitize(sourceId)), z.toString()), x.toString()), y.toString())
    }

    fun read(sourceId: String, z: Int, x: Int, y: Int): ByteArray? {
        val file = pathFor(sourceId, z, x, y)
        if (!file.isFile) {
            return null
        }
        return try {
            val bytes = file.readBytes()
            file.setLastModified(System.currentTimeMillis())
            bytes
        } catch (e: Exception) {
            Timber.w(e, "读瓦片缓存失败：%s", file.absolutePath)
            null
        }
    }

    fun write(sourceId: String, z: Int, x: Int, y: Int, bytes: ByteArray) {
        val file = pathFor(sourceId, z, x, y)
        try {
            val parent = file.parentFile
            parent?.mkdirs()
            // 临时名带随机后缀：同一格并发写也各写各的，改名是原子的，读端永远看不到半个文件
            val tmp = File(parent, "${file.name}.tmp-${System.nanoTime()}")
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file)) {
                    // renameTo 在部分文件系统上不能覆盖已存在文件
                    file.delete()
                    if (!tmp.renameTo(file)) {
                        throw java.io.IOException("无法替换瓦片文件：${file.absolutePath}")
                    }
                }
            } finally {
                if (tmp.exists()) {
                    tmp.delete()
                }
            }
        } catch (e: Exception) {
            // 缓存写失败不影响看图
            Timber.w(e, "写瓦片缓存失败：%s", file.absolutePath)
            return
        }
        if (writesSinceEvict.incrementAndGet() >= evictEveryWrites) {
            writesSinceEvict.set(0)
            evictIfNeeded()
        }
    }

    fun stats(): TileCacheStats {
        var count = 0L
        var bytes = 0L
        walkFiles { file ->
            count++
            bytes += file.length()
        }
        return TileCacheStats(fileCount = count, totalBytes = bytes)
    }

    fun clear(): TileCacheStats {
        val before = stats()
        root.deleteRecursively()
        writesSinceEvict.set(0)
        return before
    }

    fun deleteSource(sourceId: String) {
        File(root, sanitize(sourceId)).deleteRecursively()
    }

    /** 超上限时按最旧优先删，[limitBytes] ≤ 0 表示删光。 */
    fun evictToLimit(limitBytes: Long) {
        val entries = ArrayList<CachedTile>()
        walkFiles { file ->
            entries += CachedTile(
                path = file.absolutePath,
                sizeBytes = file.length(),
                lastModifiedMillis = file.lastModified(),
            )
        }
        TileCachePolicy.evictedPaths(entries, limitBytes).forEach { path ->
            runCatching { File(path).delete() }
        }
    }

    /** 按当前上限驱逐；上限未设置或为 0 时什么都不做。 */
    private fun evictIfNeeded() {
        val limit = limitBytes
        if (limit <= 0) {
            return
        }
        runCatching { evictToLimit(limit) }
            .onSuccess { Timber.d("瓦片缓存已按上限 %d MB 驱逐", limit / (1024 * 1024)) }
            .onFailure { Timber.w(it, "瓦片缓存驱逐失败") }
    }

    private fun walkFiles(onFile: (File) -> Unit) {
        val stack = ArrayDeque<File>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                // 临时文件不算缓存条目：它正在被写或即将被改名
                if (child.isDirectory) {
                    stack.addLast(child)
                } else if (!child.name.contains(TMP_MARK)) {
                    onFile(child)
                }
            }
        }
    }

    /** 目录名只允许安全字符，防止自定义源 id 被写成 `../..`。 */
    private fun sanitize(sourceId: String): String {
        val safe = sourceId.replace(Regex("[^A-Za-z0-9_-]"), "_")
        return safe.ifBlank { "unknown" }
    }

    private companion object {
        /** 每写这么多张瓦片做一次驱逐，避免每张都遍历整棵树。 */
        const val EVICT_EVERY_WRITES = 256

        /** 临时文件名的标记，统计与驱逐时跳过。 */
        const val TMP_MARK = ".tmp-"
    }
}
