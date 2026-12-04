package com.fshake.mapboard.logging

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CrashReportTest {
    private fun report(
        stackTrace: String = "java.lang.IllegalStateException: boom\n\tat com.fshake.mapboard.Foo.bar(Foo.kt:1)",
        logTail: List<String> = listOf("line-1", "line-2", "line-3"),
    ) = CrashReport(
        time = "2026-12-04 12:34:56.789",
        versionName = "2026.12.5",
        versionCode = 20261205,
        applicationId = "com.fshake.mapboard.debug",
        device = "Pixel Test",
        thread = "main",
        exceptionType = "java.lang.IllegalStateException",
        message = "boom",
        firstFrame = "com.fshake.mapboard.Foo.bar(Foo.kt:1)",
        stackTrace = stackTrace,
        logTail = logTail,
    )

    @Test
    fun formatsAndParsesRoundTrip() {
        val original = report()

        val parsed = CrashReport.parse(original.format())
        assertNotNull(parsed, "解析失败：${original.format().take(200)}")
        assertEquals(original.time, parsed!!.time)
        assertEquals(original.versionName, parsed.versionName)
        assertEquals(original.versionCode, parsed.versionCode)
        assertEquals(original.applicationId, parsed.applicationId)
        assertEquals(original.device, parsed.device)
        assertEquals(original.thread, parsed.thread)
        assertEquals(original.exceptionType, parsed.exceptionType)
        assertEquals(original.message, parsed.message)
        assertEquals(original.firstFrame, parsed.firstFrame)
        assertEquals(original.stackTrace, parsed.stackTrace)
        assertEquals(original.logTail, parsed.logTail)
    }

    @Test
    fun firstBusinessFrameSkipsFrameworkFrames() {
        val throwable = IllegalStateException("boom").apply {
            stackTrace = arrayOf(
                StackTraceElement("java.lang.Object", "toString", "Object.java", 1),
                StackTraceElement("androidx.compose.ui.Node", "measure", "Node.kt", 2),
                StackTraceElement("com.fshake.mapboard.ui.Foo", "render", "Foo.kt", 3),
                StackTraceElement("com.fshake.mapboard.Bar", "run", "Bar.kt", 4),
            )
        }

        assertEquals("com.fshake.mapboard.ui.Foo.render(Foo.kt:3)", CrashReport.firstBusinessFrame(throwable))
    }

    @Test
    fun truncatesOversizedStackTrace() {
        val huge = buildString {
            repeat(20_000) { append("\tat com.fshake.mapboard.Big.frame$it(Big.kt:$it)\n") }
        }
        val formatted = report(stackTrace = huge).format()

        assertTrue(formatted.toByteArray(Charsets.UTF_8).size <= CrashReport.MAX_BYTES)
        assertTrue(formatted.contains(CrashReport.TRUNCATED_MARK))
    }

    @Test
    fun includesLogTail() {
        val formatted = report().format()

        assertTrue(formatted.contains("-- log tail (last 50 lines) --"))
        assertTrue(formatted.contains("line-1"))
        assertTrue(formatted.contains("line-3"))
    }

    @Test
    fun hugeMessageIsTruncated() {
        val formatted = report().copy(message = "x".repeat(200_000)).format()

        assertTrue(
            formatted.toByteArray(Charsets.UTF_8).size <= CrashReport.MAX_BYTES,
            "崩溃文件超过上限：${formatted.toByteArray(Charsets.UTF_8).size}",
        )
        assertTrue(formatted.contains(CrashReport.TRUNCATED_MARK))
    }

    @Test
    fun hugeLogTailIsTruncated() {
        val tail = (1..5000).map { "log line $it with some padding to make it longer" }
        val formatted = report(logTail = tail).format()

        assertTrue(
            formatted.toByteArray(Charsets.UTF_8).size <= CrashReport.MAX_BYTES,
            "崩溃文件超过上限：${formatted.toByteArray(Charsets.UTF_8).size}",
        )
        assertTrue(formatted.contains(CrashReport.TRUNCATED_MARK))
        assertTrue(formatted.contains("log line 5000"), "应保留最后的日志行")
    }
}
