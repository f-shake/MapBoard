package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.model.TrackSession
import com.fshake.mapboard.domain.model.TrackSessionState
import com.fshake.mapboard.domain.repo.ExportTarget
import com.fshake.mapboard.domain.repo.TrackDeleteResult
import com.fshake.mapboard.domain.repo.TrackExportResult
import com.fshake.mapboard.domain.repo.TrackFinishResult
import com.fshake.mapboard.domain.repo.TrackLoadResult
import com.fshake.mapboard.domain.repo.TrackRepository
import com.fshake.mapboard.domain.repo.TrackStartResult
import com.fshake.mapboard.domain.repo.TrackStopResult

/**
 * 开始记录。
 *
 * 已在记录时直接返回 [TrackStartResult.AlreadyRecording]，不去碰仓储：重复点开始
 * 若一路传到前台服务，会走一次 `startForeground` + 一次会话创建，白白多一条空会话。
 */
class StartTrackUseCase(private val repository: TrackRepository) {
    suspend fun run(): TrackStartResult =
        if (repository.session.value is TrackSessionState.Recording) {
            TrackStartResult.AlreadyRecording
        } else {
            repository.start()
        }
}

/** 停止记录。本来就没在记录时返回 [TrackStopResult.Nothing]。 */
class StopTrackUseCase(private val repository: TrackRepository) {
    suspend fun run(): TrackStopResult =
        if (repository.session.value is TrackSessionState.Recording) {
            repository.stop()
        } else {
            TrackStopResult.Nothing
        }
}

/** 续记未结束的会话。 */
class ResumeTrackUseCase(private val repository: TrackRepository) {
    /** [id] 为空 = 接着崩溃留下的未结束会话；否则是用户主动挑的一条历史轨迹。 */
    suspend fun run(id: Long? = null): TrackStartResult =
        if (id == null) repository.resume() else repository.resume(id)
}

/** 结束未结束的会话（不继续记），收尾并生成文件。 */
class FinishLeftoverTrackUseCase(private val repository: TrackRepository) {
    suspend fun run(): TrackFinishResult = repository.finishLeftover()
}

/** 列出全部未删除的会话，新在前。 */
class ListTracksUseCase(private val repository: TrackRepository) {
    suspend fun run(): List<TrackSession> = repository.list()
}

/** 删除一条轨迹：库软删 + GPX 硬删。 */
class DeleteTrackUseCase(private val repository: TrackRepository) {
    suspend fun run(id: Long): TrackDeleteResult = repository.delete(id)
}

/** 读取一条轨迹的全部点与统计（用于叠加与详情）。 */
class LoadTrackUseCase(private val repository: TrackRepository) {
    suspend fun run(id: Long): TrackLoadResult = repository.load(id)
}

/** 导出到系统文件选择器给的位置。 */
class ExportTrackUseCase(private val repository: TrackRepository) {
    suspend fun run(id: Long, uri: String): TrackExportResult {
        if (uri.isBlank()) {
            return TrackExportResult.Failed(com.fshake.mapboard.domain.error.TrackError.ExportFailed("目标地址为空"))
        }
        return repository.export(id, ExportTarget(uri))
    }
}

/** 找未结束的会话；没有则返回 null。 */
class FindUnfinishedTrackUseCase(private val repository: TrackRepository) {
    suspend fun run(): TrackSession? = repository.findUnfinished()
}
