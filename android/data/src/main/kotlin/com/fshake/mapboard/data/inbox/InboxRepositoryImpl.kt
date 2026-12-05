package com.fshake.mapboard.data.inbox

import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.data.util.InboxNames
import com.fshake.mapboard.domain.AppDispatchers
import com.fshake.mapboard.domain.model.InboxFile
import com.fshake.mapboard.domain.model.InboxFileKind
import com.fshake.mapboard.domain.repo.InboxRepository
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.withContext

/**
 * 收件箱仓储：只看 `files/inbox` 的直接子文件。
 *
 * 这里是匿名 FTP 的落地目录，内容完全由外部客户端决定，所以两条原则：
 * 单个文件读不出大小/时间时跳过它，而不是让整次列表失败（一个坏文件不该让抽屉空掉）；
 * 任何名字先过 [InboxNames] 再碰文件系统，避免界面传来的字符串把删除带出收件箱。
 * 那份校验与导入侧共用同一处实现——两边口径不一致时，“列得出来”的文件会删不掉、导不进。
 *
 * 调度器从 [AppDispatchers] 取而不是写死 `Dispatchers.IO`：与 `:data` 里其他仓储一致，
 * 测试也能整体替换。收件箱可能上千个文件，读写一律不在调用线程上做。
 */
@Singleton
class InboxRepositoryImpl @Inject constructor(
    private val appFiles: AppFiles,
    private val dispatchers: AppDispatchers,
) : InboxRepository {

    override suspend fun list(): List<InboxFile> = withContext(dispatchers.io) {
        val root = appFiles.inbox
        if (!root.isDirectory) {
            // 收件箱还没建出来（首启、或系统清过应用目录）不是错误：界面看到空列表即可
            return@withContext emptyList()
        }
        root.listFiles().orEmpty()
            .asSequence()
            .filter { it.isFile } // 只列文件；目录由 FTP 客户端自己管理，不该出现在导入列表里
            .mapNotNull(::readEntry)
            // 刚上传的排最前：点导入时不用在长列表里往下翻
            .sortedByDescending { it.modifiedAtMillis }
            .toList()
    }

    override suspend fun delete(name: String): Boolean = withContext(dispatchers.io) {
        // 目录不在这里删：传进来的名字是“文件”，目录交给用户自己处理
        val file = InboxNames.existingFile(appFiles.inbox, name) ?: return@withContext false
        file.delete()
    }

    /**
     * 单条读取：大小/时间取不到就当这一项读取失败，跳过而不是让整次列表失败。
     *
     * `lastModified` 的语义在各文件系统上不完全一致，但排序只需要相对次序；
     * 取不到时 Java 返回 0，仍能参与排序，不会把文件弄丢。
     */
    private fun readEntry(file: File): InboxFile? = runCatching {
        InboxFile(
            name = file.name,
            sizeBytes = file.length(),
            modifiedAtMillis = file.lastModified(),
            kind = if (file.extension.equals("mbmpkg", ignoreCase = true)) {
                InboxFileKind.PACKAGE
            } else {
                InboxFileKind.OTHER
            },
        )
    }.getOrNull()
}
