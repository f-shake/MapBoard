package com.fshake.mapboard.data

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 目录策略的纯 JVM 单测：只依赖 java.io.File，不需要 Android 运行时。
 */
class AppFilesTest {
    @TempDir
    lateinit var filesDir: File

    @Test
    fun createsSubdirectories() {
        val appFiles = AppFiles(filesDir)

        assertTrue(appFiles.ensureDirectories(), "ensureDirectories 应返回 true")
        appFiles.directories.forEach { directory ->
            assertTrue(directory.isDirectory, "目录未创建：${directory.name}")
        }
    }

    @Test
    fun pathsAreUnderFilesDir() {
        val appFiles = AppFiles(filesDir)
        appFiles.ensureDirectories()

        val prefix = filesDir.canonicalPath + File.separator
        assertEquals(6, appFiles.directories.size, "目录档位应固定为 6 个（A4 新增轨迹目录）")
        appFiles.directories.forEach { directory ->
            assertTrue(
                directory.canonicalPath.startsWith(prefix),
                "目录不在 filesDir 下：${directory.canonicalPath}",
            )
        }
    }

    @Test
    fun repeatedEnsureIsIdempotent() {
        val appFiles = AppFiles(filesDir)

        assertTrue(appFiles.ensureDirectories(), "第一次建目录应成功")
        assertTrue(appFiles.ensureDirectories(), "第二次建目录应成功且不抛异常")

        val names = filesDir.listFiles()?.map { it.name }?.sorted().orEmpty()
        assertEquals(listOf("crash", "data", "inbox", "logs", "prefs", "tracks"), names)
    }
}
