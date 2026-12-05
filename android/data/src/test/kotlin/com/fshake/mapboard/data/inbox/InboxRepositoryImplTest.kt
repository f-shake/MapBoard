package com.fshake.mapboard.data.inbox

import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.model.InboxFileKind
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 收件箱仓储的纯 JVM 单测：临时目录当 `filesDir`，不碰 Android API。
 */
class InboxRepositoryImplTest {

    @TempDir
    lateinit var filesDir: File

    @Test
    fun emptyInboxReturnsEmptyList() = runBlocking {
        assertTrue(repository().list().isEmpty())
    }

    @Test
    fun missingInboxDirectoryReturnsEmptyList() = runBlocking {
        // 首启时目录可能还没建：这是空状态，不是错误
        val repository = InboxRepositoryImpl(AppFiles(filesDir), testDispatchers())

        assertTrue(repository.list().isEmpty())
    }

    @Test
    fun listsNewestFirst() = runBlocking {
        createFile("old.mbmpkg", modifiedAtMillis = 1_000L)
        createFile("newest.mbmpkg", modifiedAtMillis = 3_000L)
        createFile("middle.txt", modifiedAtMillis = 2_000L)

        assertEquals(
            listOf("newest.mbmpkg", "middle.txt", "old.mbmpkg"),
            repository().list().map { it.name },
        )
    }

    @Test
    fun passesSizeAndModifiedTimeThrough() = runBlocking {
        val modifiedAt = 1_700_000_000_000L
        createFile("big.mbmpkg", sizeBytes = 12, modifiedAtMillis = modifiedAt)

        val entry = repository().list().single()

        assertEquals("big.mbmpkg", entry.name)
        assertEquals(12L, entry.sizeBytes)
        assertEquals(modifiedAt, entry.modifiedAtMillis)
    }

    @Test
    fun classifiesPackageExtensionCaseInsensitively() = runBlocking {
        createFile("a.mbmpkg")
        createFile("b.MBMPKG")
        createFile("c.mblpkg")
        createFile("d.txt")

        val kinds = repository().list().associate { it.name to it.kind }

        assertEquals(InboxFileKind.PACKAGE, kinds["a.mbmpkg"])
        assertEquals(InboxFileKind.PACKAGE, kinds["b.MBMPKG"])
        assertEquals(InboxFileKind.OTHER, kinds["c.mblpkg"])
        assertEquals(InboxFileKind.OTHER, kinds["d.txt"])
    }

    @Test
    fun ignoresSubDirectories() = runBlocking {
        createFile("top.txt")
        File(filesDir, "inbox/sub").mkdirs()
        File(filesDir, "inbox/sub/inner.mbmpkg").apply {
            parentFile?.mkdirs()
            writeBytes(ByteArray(1))
        }

        assertEquals(listOf("top.txt"), repository().list().map { it.name })
    }

    @Test
    fun rejectsUnsafeNamesWithoutDeletingAnything() = runBlocking {
        val outside = File(filesDir, "outside.txt").apply { writeBytes(ByteArray(1)) }
        createFile("inside.txt")
        val repository = repository()

        assertFalse(repository.delete("../outside.txt"), ".. 必须被拒绝")
        assertFalse(repository.delete("a/b"), "斜杠必须被拒绝")
        assertFalse(repository.delete("a\\b"), "反斜杠必须被拒绝")
        assertFalse(repository.delete("bad\u0000name"), "控制字符必须被拒绝")

        assertTrue(outside.exists(), "收件箱之外的文件不能被删")
        assertTrue(File(filesDir, "inbox/inside.txt").exists(), "收件箱里的文件也不能被误删")
    }

    @Test
    fun deletesExistingFileAndReturnsTrue() = runBlocking {
        createFile("gone.mbmpkg")
        val repository = repository()

        assertTrue(repository.delete("gone.mbmpkg"))
        assertFalse(File(filesDir, "inbox/gone.mbmpkg").exists())
        assertFalse(repository.delete("gone.mbmpkg"), "已经删掉的文件再删应返回 false")
    }

    @Test
    fun deletesFileWhoseNameContainsDoubleDot() = runBlocking {
        // a..b.mbmpkg 是完全合法的文件名：早先的实现一见 ".." 就拒，
        // 结果这类文件列得出来、却永远删不掉也导不进（见 InboxNames 的注释）
        createFile("a..b.mbmpkg")
        val repository = repository()

        assertEquals(listOf("a..b.mbmpkg"), repository.list().map { it.name })
        assertTrue(repository.delete("a..b.mbmpkg"))
        assertFalse(File(filesDir, "inbox/a..b.mbmpkg").exists())
    }

    @Test
    fun rejectsDotAndDoubleDotAsWholeName() = runBlocking {
        createFile("keep.txt")
        val repository = repository()

        assertFalse(repository.delete("."))
        assertFalse(repository.delete(".."))
        assertTrue(File(filesDir, "inbox/keep.txt").exists(), "收件箱里的文件不能被误删")
    }

    private fun repository(): InboxRepositoryImpl {
        val appFiles = AppFiles(filesDir).apply { ensureDirectories() }
        return InboxRepositoryImpl(appFiles, testDispatchers())
    }

    private fun createFile(
        name: String,
        sizeBytes: Int = 0,
        modifiedAtMillis: Long = 1_000L,
    ): File = File(filesDir, "inbox/$name").apply {
        parentFile?.mkdirs()
        writeBytes(ByteArray(sizeBytes))
        assertTrue(
            setLastModified(modifiedAtMillis),
            "临时文件系统应支持设置修改时间（否则排序断言没有意义）",
        )
    }

    /**
     * 纯 JVM 里没有 Android 主线程，`AppDispatchers` 的默认 main 会去摸 Looper，
     * 所以三个调度器都显式给 Unconfined：测试不关心线程切换，只关心结果。
     */
    private fun testDispatchers() = AppDispatchers(
        io = Dispatchers.Unconfined,
        default = Dispatchers.Unconfined,
        main = Dispatchers.Unconfined,
    )
}
