package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.error.FileChannelNotice
import com.fshake.mapboard.domain.model.FtpServerState
import com.fshake.mapboard.domain.model.InboxFile
import com.fshake.mapboard.domain.model.InboxFileKind
import com.fshake.mapboard.domain.repo.FtpDirectory
import com.fshake.mapboard.domain.repo.FtpServerRepository
import com.fshake.mapboard.domain.repo.FtpStartResult
import com.fshake.mapboard.domain.repo.InboxRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

/**
 * 文件通道用例：只做编排与错误映射，仓储行为用假实现固定。
 */
class FileChannelUseCasesTest {

    @Test
    fun startFtpPassesRepositoryResultThrough() = runBlocking {
        val running = FtpServerState.Running(listOf("192.168.1.5"), 2222, 42L)
        val repository = FakeFtpServerRepository().apply {
            startResult = FtpStartResult.Started(running)
        }

        val result = StartFtpUseCase(repository).run()

        assertSame(running, (result as FtpStartResult.Started).state)
        assertEquals(1, repository.startCalls)
    }

    @Test
    fun deleteReturnsFileMissingWhenRepositoryCannotDelete() = runBlocking {
        val repository = FakeInboxRepository().apply { deleteResult = false }

        assertEquals(FileChannelError.FileMissing, DeleteInboxFileUseCase(repository).run("gone.mbmpkg"))
    }

    @Test
    fun deleteReturnsNullWhenRepositoryDeletes() = runBlocking {
        val repository = FakeInboxRepository().apply { deleteResult = true }

        assertNull(DeleteInboxFileUseCase(repository).run("a.mbmpkg"))
        assertEquals(listOf("a.mbmpkg"), repository.deleted)
    }

    @Test
    fun listInboxPassesFilesThrough() = runBlocking {
        val files = listOf(InboxFile("a.mbmpkg", 10L, 1L, InboxFileKind.PACKAGE))
        val repository = FakeInboxRepository().apply { this.files = files }

        assertEquals(files, ListInboxUseCase(repository).run())
    }
}

private class FakeFtpServerRepository : FtpServerRepository {

    private val mutableState = MutableStateFlow<FtpServerState>(FtpServerState.Stopped)

    override val state: StateFlow<FtpServerState> = mutableState

    var startResult: FtpStartResult = FtpStartResult.Failed(FileChannelError.NoAddress)
    var startCalls = 0
    var stopCalls = 0

    val requestedDirectories = mutableListOf<FtpDirectory>()

    private var notice: FileChannelNotice? = null

    override suspend fun start(directory: FtpDirectory): FtpStartResult {
        startCalls++
        requestedDirectories += directory
        return startResult
    }

    override suspend fun stop() {
        stopCalls++
    }

    override fun localAddresses(): List<String> = emptyList()

    override fun postNotice(notice: FileChannelNotice) {
        this.notice = notice
    }

    override fun takeNotice(): FileChannelNotice? = notice.also { notice = null }
}

private class FakeInboxRepository : InboxRepository {

    var files: List<InboxFile> = emptyList()
    var deleteResult = true
    val deleted = mutableListOf<String>()

    override suspend fun list(): List<InboxFile> = files

    override suspend fun delete(name: String): Boolean {
        deleted += name
        return deleteResult
    }
}
