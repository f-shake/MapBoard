package com.fshake.mapboard.data.basemap

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** 文件缓存：写读、统计、清空、LRU、id 消毒。 */
class FileTileCacheTest {

    @TempDir
    lateinit var temp: File

    private fun cache() = FileTileCache(File(temp, "tiles"))

    @Test
    fun writeThenRead() {
        val cache = cache()
        val bytes = byteArrayOf(1, 2, 3)

        cache.write("esri-imagery", 14, 13500, 6788, bytes)

        assertTrue(cache.read("esri-imagery", 14, 13500, 6788)!!.contentEquals(bytes))
    }

    @Test
    fun missReturnsNull() {
        assertNull(cache().read("esri-imagery", 1, 1, 1))
    }

    @Test
    fun statsCountFilesAndBytes() {
        val cache = cache()
        cache.write("a", 1, 1, 1, ByteArray(10))
        cache.write("b", 1, 1, 1, ByteArray(20))

        val stats = cache.stats()

        assertEquals(2, stats.fileCount)
        assertEquals(30, stats.totalBytes)
    }

    @Test
    fun clearDeletesEverythingAndReports() {
        val cache = cache()
        cache.write("a", 1, 1, 1, ByteArray(10))

        val cleared = cache.clear()

        assertEquals(1, cleared.fileCount)
        assertEquals(0, cache.stats().fileCount)
    }

    @Test
    fun evictRemovesOldestUntilUnderLimit() {
        val cache = cache()
        cache.write("a", 1, 1, 1, ByteArray(100))
        val first = cache.pathFor("a", 1, 1, 1).apply { setLastModified(1_000L) }
        cache.write("a", 2, 1, 1, ByteArray(100))
        val second = cache.pathFor("a", 2, 1, 1).apply { setLastModified(2_000L) }
        val third = cache.pathFor("b", 1, 1, 1).also { it.parentFile?.mkdirs(); it.writeBytes(ByteArray(100)) }
        third.setLastModified(3_000L)

        cache.evictToLimit(limitBytes = 150)

        assertTrue(!first.exists())
        assertTrue(!second.exists())
        assertTrue(third.exists())
    }

    @Test
    fun sourceIdIsSanitized() {
        val cache = cache()
        cache.write("../evil", 1, 1, 1, ByteArray(1))

        val file = cache.pathFor("../evil", 1, 1, 1)

        assertTrue(file.canonicalPath.startsWith(File(temp, "tiles").canonicalPath))
    }

    @Test
    fun writeLeavesNoTemporaryFile() {
        val cache = cache()

        cache.write("a", 1, 1, 1, ByteArray(4))

        val leftovers = File(temp, "tiles").walk()
            .filter { it.isFile && it.name.contains(".tmp-") }
            .toList()
        assertTrue(leftovers.isEmpty(), "不该留下临时文件：$leftovers")
    }

    @Test
    fun limitIsEnforcedWhileWriting() {
        // 生产环境每 256 张驱逐一次；这里传 1，让每次写都检查上限
        val cache = FileTileCache(File(temp, "tiles"), evictEveryWrites = 1)
        cache.limitBytes = 300

        repeat(60) { index -> cache.write("a", 1, index, 1, ByteArray(10)) }

        val stats = cache.stats()
        assertTrue(stats.totalBytes <= 300, "上限必须被执行，实际 ${stats.totalBytes} 字节")
        assertTrue(stats.fileCount in 1..30, "应只留最近的若干张，实际 ${stats.fileCount} 个")
    }

    @Test
    fun zeroLimitMeansNoEviction() {
        val cache = FileTileCache(File(temp, "tiles"), evictEveryWrites = 1)
        cache.limitBytes = 0

        repeat(20) { index -> cache.write("a", 1, index, 1, ByteArray(10)) }

        assertEquals(20, cache.stats().fileCount)
    }

    @Test
    fun deleteSourceRemovesOnlyThatSource() {
        val cache = cache()
        cache.write("a", 1, 1, 1, ByteArray(1))
        cache.write("b", 1, 1, 1, ByteArray(1))

        cache.deleteSource("a")

        assertEquals(1, cache.stats().fileCount)
    }
}
