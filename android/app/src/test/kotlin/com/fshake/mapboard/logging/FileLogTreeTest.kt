package com.fshake.mapboard.logging

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import timber.log.Timber

class FileLogTreeTest {
    private val fixedNow = Instant.parse("2026-12-04T12:34:56Z")

    private fun tree(directory: File, maxBytes: Long = 2 * 1024 * 1024, keepFiles: Int = 3) =
        FileLogTree(
            logFiles = LogFiles(directory),
            maxBytes = maxBytes,
            keepFiles = keepFiles,
            now = { fixedNow },
            zone = ZoneOffset.UTC,
        )

    @Test
    fun appendsFormattedLine(@TempDir directory: File) {
        val tree = tree(directory)
        Timber.plant(tree)
        try {
            Timber.tag("MapBoard").i("启动完成")
        } finally {
            Timber.uprootAll()
        }

        val text = File(directory, "mapboard.log").readText(Charsets.UTF_8)
        assertTrue(text.contains("I/MapBoard: 启动完成"), "实际内容：$text")
        assertTrue(Regex("""^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").containsMatchIn(text))
    }

    @Test
    fun rotatesAtSizeLimit(@TempDir directory: File) {
        val tree = tree(directory, maxBytes = 200)
        repeat(10) { tree.log(4, "MapBoard", "第 $it 条日志，用来把文件撑到上限", null) }

        assertTrue(File(directory, "mapboard.log.1").isFile, "应当生成 mapboard.log.1")
    }

    @Test
    fun keepsAtMostThreeFiles(@TempDir directory: File) {
        val tree = tree(directory, maxBytes = 100)
        repeat(20) { tree.log(4, "MapBoard", "溢出测试 message $it", null) }

        val names = directory.listFiles().orEmpty().map { it.name }.filter { it.startsWith("mapboard.log") }
        assertEquals(3, names.size, "实际文件：$names")
        assertTrue(names.contains("mapboard.log"))
        assertTrue(names.contains("mapboard.log.1"))
        assertTrue(names.contains("mapboard.log.2"))
    }

    @Test
    fun createsDirectoryOnDemand(@TempDir root: File) {
        val directory = File(root, "logs/not-yet-created")
        assertFalse(directory.exists())

        tree(directory).log(4, "MapBoard", "目录按需创建", null)

        assertTrue(File(directory, "mapboard.log").isFile)
    }

    @Test
    fun firstRotationIsNotReportedAsFailure(@TempDir directory: File) {
        val logFiles = LogFiles(directory)
        val tree = FileLogTree(
            logFiles = logFiles,
            maxBytes = 100,
            keepFiles = 3,
            now = { fixedNow },
            zone = ZoneOffset.UTC,
        )

        repeat(5) { tree.log(4, "MapBoard", "第一条日志很长很长很长很长 $it", null) }

        assertFalse(File(directory, "mapboard.log").readText(Charsets.UTF_8).contains("轮转失败"))
        assertFalse(logFiles.consumeRotationFailure(), "首次轮转不应被记为失败")
    }

    @Test
    fun stopsWritingAfterFailureWithoutThrowing(@TempDir root: File) {
        val blocked = File(root, "logs-as-file").apply { writeText("我不是目录") }
        val tree = tree(blocked)

        tree.log(4, "MapBoard", "第一次写会失败", null)

        assertTrue(tree.isDisabled)
        // 再写一次不应抛异常
        tree.log(4, "MapBoard", "第二次写入", null)
    }
}
