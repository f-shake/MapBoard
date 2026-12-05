package com.fshake.mapboard.data.project

import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.ImportProgress
import com.fshake.mapboard.domain.model.ImportStage
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 导入进度上报：阶段顺序、字节累计口径、失败时停在哪一阶段。
 *
 * 造包方式与 [MbmpkgImporterTest] 相同（zip 里只放两个根级条目），
 * 这样用例失败时可以先排除“包本身不合法”这个原因。
 */
class MbmpkgImporterProgressTest {

    @TempDir
    lateinit var temp: File

    private val layersJson = """{"Layers":[{"Name":"图层一","SourceName":"T1"}]}"""

    /** 200 KiB：足够跨过好几个 64 KiB 的上报步长，又不用在测试里搬大文件。 */
    private val geodatabase = ByteArray(200 * 1024) { (it % 251).toByte() }

    private fun paths(): ProjectPaths = ProjectPaths(
        dataDir = File(temp, "data"),
        prefsDir = File(temp, "prefs"),
    ).apply { ensure() }

    private fun packageFile(): File {
        val file = File(temp, "包.mbmpkg")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("layers.json"))
            zip.write(layersJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("layers.geodatabase"))
            zip.write(geodatabase)
            zip.closeEntry()
        }
        return file
    }

    /** 跑一次导入并把进度回调按调用顺序收下来。 */
    private fun collectProgress(
        file: File,
        packageName: String? = "包",
    ): Pair<ProjectError?, List<ImportProgress>> {
        val events = mutableListOf<ImportProgress>()
        val error = MbmpkgImporter(paths()).import(file, packageName) { events += it }
        return error to events
    }

    @Test
    fun stagesArriveInOrder() {
        val (error, events) = collectProgress(packageFile())

        assertNull(error, "合法包应当导入成功")
        assertTrue(events.isNotEmpty(), "进度回调一次都没触发")
        val expected = listOf(
            ImportStage.INSPECTING,
            ImportStage.EXTRACTING,
            ImportStage.DECODING,
            ImportStage.REPLACING,
        )
        val firstSeen = expected.map { stage -> events.indexOfFirst { it.stage == stage } }
        assertTrue(
            firstSeen.none { it < 0 },
            "阶段缺失：$firstSeen（实际阶段 ${events.map { it.stage }}）",
        )
        assertEquals(
            firstSeen.sorted(),
            firstSeen,
            "阶段顺序不对：${events.map { it.stage }}",
        )
    }

    @Test
    fun extractingProgressOnlyMovesForwardAndEndsAtTotal() {
        val (error, events) = collectProgress(packageFile())
        assertNull(error)

        val extracting = events.filter { it.stage == ImportStage.EXTRACTING }
        assertTrue(extracting.size > 2, "解包阶段至少要报几次，实际 ${extracting.size} 次")

        val expectedTotal = layersJson.toByteArray(Charsets.UTF_8).size.toLong() +
            geodatabase.size.toLong()
        assertEquals(
            expectedTotal,
            extracting.first().totalBytes,
            "解包总量应是两个条目解压后大小之和",
        )

        extracting.zipWithNext { previous, next ->
            assertTrue(
                next.doneBytes >= previous.doneBytes,
                "解包进度回退：${previous.doneBytes} → ${next.doneBytes}",
            )
        }

        val last = extracting.last()
        assertEquals(last.totalBytes, last.doneBytes, "最后一次解包应报满（$last）")
        assertEquals(expectedTotal, last.doneBytes)
    }

    @Test
    fun extractingReportsAtMostEverySixtyFourKibibytes() {
        val (_, events) = collectProgress(packageFile())
        val extracting = events.filter { it.stage == ImportStage.EXTRACTING }

        // 阈值判定是“累计到 64 KiB 才报一次”，所以两次上报之间最多多出一个读块（8 KiB）
        val maxStep = 64 * 1024L + 8 * 1024L
        extracting.zipWithNext { previous, next ->
            val step = next.doneBytes - previous.doneBytes
            assertTrue(step <= maxStep, "两次上报之间跨了 $step 字节，超过 64 KiB 的上报节奏")
        }
    }

    @Test
    fun progressWithTotalHasFractionInRange() {
        val (_, events) = collectProgress(packageFile())

        val withTotal = events.filter { it.totalBytes > 0 }
        assertTrue(withTotal.isNotEmpty(), "确定进度的上报一次都没有")
        withTotal.forEach { event ->
            val fraction = event.fraction
            assertTrue(fraction != null && fraction in 0f..1f, "进度比例越界：$event")
        }
    }

    @Test
    fun nonZipStillReportsInspectingAndFailsWithNotZip() {
        val file = File(temp, "坏.mbmpkg").apply { writeText("这不是 zip") }

        val (error, events) = collectProgress(file, "坏")

        assertTrue(error is ProjectError.NotZip, "实际错误：$error")
        assertTrue(
            events.any { it.stage == ImportStage.INSPECTING },
            "失败路径也要先报 INSPECTING，否则界面在读取阶段没有任何反馈",
        )
    }
}
