package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.error.TrackError
import com.fshake.mapboard.domain.error.TrackNotice
import com.fshake.mapboard.domain.model.LocationSample
import com.fshake.mapboard.domain.model.TrackGeometry
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.domain.model.TrackStatus
import com.fshake.mapboard.domain.repo.ExportTarget
import com.fshake.mapboard.domain.repo.TrackDeleteResult
import com.fshake.mapboard.domain.repo.TrackExportResult
import com.fshake.mapboard.domain.repo.TrackFinishResult
import com.fshake.mapboard.domain.repo.TrackLoadResult
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackStartResult
import com.fshake.mapboard.domain.repo.TrackStopResult
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * 轨迹用例：已在记录时不重复开、停止幂等、导出参数校验与委派。
 */
class TrackUseCasesTest {

    private fun session(id: Long = 1L, status: TrackStatus = TrackStatus.RECORDING) = TrackSession(
        id = id,
        name = "20261205-143012",
        startedAtUtc = Instant.parse("2026-12-05T06:30:12Z"),
        endedAtUtc = if (status == TrackStatus.COMPLETED) Instant.parse("2026-12-05T06:40:12Z") else null,
        status = status,
        stats = TrackStats.Empty,
        gpxFile = null,
    )

    private class FakeTrackRepository : TrackRepository {
        override val session = MutableStateFlow<TrackSessionState>(TrackSessionState.Idle)
        override val stats = MutableStateFlow<TrackStats?>(null)
        override val marker = MutableStateFlow<LocationSample?>(null)
        override val acceptedPoint = MutableStateFlow<TrackPoint?>(null)
        override val notice = MutableStateFlow<TrackNotice?>(null)

        var startCalls = 0
        var stopCalls = 0
        var resumeCalls = 0
        var finishCalls = 0
        var lastExportTarget: ExportTarget? = null

        var startResult: TrackStartResult = TrackStartResult.Started
        var stopResult: TrackStopResult = TrackStopResult.Nothing
        var exportResult: TrackExportResult = TrackExportResult.Exported
        var sessions: List<TrackSession> = emptyList()

        override suspend fun start(): TrackStartResult {
            startCalls += 1
            return startResult
        }

        override suspend fun stop(): TrackStopResult {
            stopCalls += 1
            return stopResult
        }

        override suspend fun resume(): TrackStartResult {
            resumeCalls += 1
            return startResult
        }

        override suspend fun finishLeftover(): TrackFinishResult {
            finishCalls += 1
            return TrackFinishResult.Finished(session = sessions.first(), gpxWritten = true)
        }

        override fun dismissNotice() = Unit

        override fun postNotice(notice: TrackNotice) {
            this.notice.value = notice
        }

        override suspend fun list(): List<TrackSession> = sessions

        override suspend fun load(id: Long): TrackLoadResult =
            TrackLoadResult.Loaded(TrackGeometry(points = emptyList(), stats = TrackStats.Empty))

        override suspend fun delete(id: Long): TrackDeleteResult = TrackDeleteResult.Deleted

        override suspend fun export(id: Long, target: ExportTarget): TrackExportResult {
            lastExportTarget = target
            return exportResult
        }

        override suspend fun retryGpx(id: Long): TrackFinishResult =
            TrackFinishResult.Failed(TrackError.LeftoverMissing)

        override suspend fun findUnfinished(): TrackSession? = sessions.firstOrNull {
            it.status == TrackStatus.RECORDING
        }

        override suspend fun onServiceStopped() = Unit
    }

    private val repository = FakeTrackRepository()

    @Test
    fun startReturnsAlreadyRecordingWithoutTouchingRepository() = runBlocking {
        repository.session.value = TrackSessionState.Recording(session(), resumed = false)

        val result = StartTrackUseCase(repository).run()

        assertEquals(TrackStartResult.AlreadyRecording, result)
        assertEquals(0, repository.startCalls)
    }

    @Test
    fun startDelegatesWhenIdle() = runBlocking {
        val result = StartTrackUseCase(repository).run()

        assertEquals(TrackStartResult.Started, result)
        assertEquals(1, repository.startCalls)
    }

    @Test
    fun stopReturnsNothingWhenNotRecording() = runBlocking {
        val result = StopTrackUseCase(repository).run()

        assertEquals(TrackStopResult.Nothing, result)
        assertEquals(0, repository.stopCalls)
    }

    @Test
    fun stopDelegatesWhenRecording() = runBlocking {
        repository.session.value = TrackSessionState.Recording(session(), resumed = false)

        StopTrackUseCase(repository).run()

        assertEquals(1, repository.stopCalls)
    }

    @Test
    fun exportRejectsBlankTargetWithoutCallingRepository() = runBlocking {
        val result = ExportTrackUseCase(repository).run(1L, "  ")

        assertTrue(result is TrackExportResult.Failed)
        assertTrue((result as TrackExportResult.Failed).error is TrackError.ExportFailed)
        assertNull(repository.lastExportTarget)
    }

    @Test
    fun exportPassesUriToRepository() = runBlocking {
        ExportTrackUseCase(repository).run(7L, "content://downloads/7")

        assertEquals("content://downloads/7", repository.lastExportTarget?.uri)
    }

    @Test
    fun listPassesRepositoryOrderThrough() = runBlocking {
        repository.sessions = listOf(session(2L, TrackStatus.COMPLETED), session(1L))

        val list = ListTracksUseCase(repository).run()

        assertEquals(listOf(2L, 1L), list.map { it.id })
    }

    @Test
    fun findUnfinishedReturnsRecordingSession() = runBlocking {
        repository.sessions = listOf(session(2L, TrackStatus.COMPLETED), session(3L))

        val unfinished = FindUnfinishedTrackUseCase(repository).run()

        assertEquals(3L, unfinished?.id)
    }

    @Test
    fun resumeDelegatesToRepository() = runBlocking {
        ResumeTrackUseCase(repository).run()

        assertEquals(1, repository.resumeCalls)
    }
}
