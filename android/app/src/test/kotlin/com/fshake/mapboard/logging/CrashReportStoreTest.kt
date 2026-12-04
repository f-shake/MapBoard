package com.fshake.mapboard.logging

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CrashReportStoreTest {
    private fun report(message: String = "boom") = CrashReport(
        time = "2026-12-04 12:34:56.789",
        versionName = "2026.12.5",
        versionCode = 20261205,
        applicationId = "com.fshake.mapboard.debug",
        device = "Pixel Test",
        thread = "main",
        exceptionType = "java.lang.IllegalStateException",
        message = message,
        firstFrame = "com.fshake.mapboard.Foo.bar(Foo.kt:1)",
        stackTrace = "java.lang.IllegalStateException: $message",
        logTail = emptyList(),
    )

    @Test
    fun takePendingReturnsNullWhenNoFile(@TempDir directory: File) {
        assertNull(CrashReportStore(directory).takePending())
    }

    @Test
    fun takePendingMovesFileToShown(@TempDir directory: File) {
        val store = CrashReportStore(directory)
        assertTrue(store.write(report()))

        val first = store.takePending()
        assertNotNull(first)
        assertEquals("boom", first!!.message)
        assertNull(store.takePending(), "第二次不应再返回同一份报告")
        assertTrue(File(directory, "last-crash.shown.txt").isFile)
    }

    @Test
    fun corruptFileIsIgnored(@TempDir directory: File) {
        val store = CrashReportStore(directory)
        store.pendingFile.writeText("这不是崩溃文件", Charsets.UTF_8)

        assertNull(store.takePending())
        assertTrue(File(directory, "last-crash.corrupt.txt").isFile)
        assertTrue(store.pendingFile.exists().not())
    }

    @Test
    fun writeKeepsLatestOnly(@TempDir directory: File) {
        val store = CrashReportStore(directory)
        store.write(report("first"))
        store.write(report("second"))

        assertNotNull(store.takePending())
        assertTrue(store.pendingFile.exists().not())
        val shown = store.lastShown()
        assertNotNull(shown)
        // 第二次写入覆盖第一次，因此取出的应是 second
        assertEquals("second", shown!!.message)
    }
}
