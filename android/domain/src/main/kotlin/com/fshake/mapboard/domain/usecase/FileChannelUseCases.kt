package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.error.FileChannelError
import com.fshake.mapboard.domain.model.InboxFile
import com.fshake.mapboard.domain.repo.FtpDirectory
import com.fshake.mapboard.domain.repo.FtpServerRepository
import com.fshake.mapboard.domain.repo.FtpStartResult
import com.fshake.mapboard.domain.repo.InboxRepository

/** 打开 FTP：成功返回带地址的 Running，失败返回原因。[directory] 决定对外暴露哪个目录。 */
class StartFtpUseCase(private val repository: FtpServerRepository) {
    suspend fun run(directory: FtpDirectory = FtpDirectory.MAP_PACKAGE): FtpStartResult =
        repository.start(directory)
}

/** 关闭 FTP。重复调用是空操作。 */
class StopFtpUseCase(private val repository: FtpServerRepository) {
    suspend fun run() = repository.stop()
}

/** 列收件箱；目录还没建出来时是空列表，不是错误。 */
class ListInboxUseCase(private val repository: InboxRepository) {
    suspend fun run(): List<InboxFile> = repository.list()
}

/** 删收件箱文件；返回 null 表示删掉了，否则是给用户看的失败原因。 */
class DeleteInboxFileUseCase(private val repository: InboxRepository) {
    suspend fun run(name: String): FileChannelError? =
        if (repository.delete(name)) null else FileChannelError.FileMissing
}

/**
 * 从收件箱导入**不**单独立一个用例。
 *
 * 收件箱导入与系统文件选择器导入是同一条管线（只差来源），编排分别在
 * `ProjectRepository.importPackage` 与 [com.fshake.mapboard.domain.usecase.ImportPackageUseCase]
 * 里；在域层再包一层“先 exists 再 import”只会多一次查盘，而且文件消失这件事
 * `importPackage` 自己就会报 `ProjectError.InboxFileMissing`。
 */
