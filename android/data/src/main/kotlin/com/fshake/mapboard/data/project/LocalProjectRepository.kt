package com.fshake.mapboard.data.project

import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.contract.layers.LayersJsonPatcher
import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.data.util.InboxNames
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.model.ImportProgress
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.domain.model.ImportStage
import com.fshake.mapboard.domain.model.ProjectSource
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.repo.ImportResult
import com.fshake.mapboard.domain.repo.ProjectLoadResult
import com.fshake.mapboard.domain.repo.ProjectRepository
import java.io.File
import java.io.InputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import timber.log.Timber

/**
 * 工程仓储的本地实现：读写 `data/project/` 与 `prefs/layer-prefs.json`。
 *
 * 只有 [ContentSource] 一处可能碰 Android，其余是纯 `java.io`，
 * 所以 JVM 单测能覆盖“读 27 层 golden / 缺库 / 偏好合并”这些主路径。
 *
 * 收件箱目录从 [AppFiles] 取，而不是往 [ProjectPaths] 里塞：[ProjectPaths] 的职责只有
 * “工程与偏好”，收件箱是 FTP 那侧的目录，混进来会让导入之外的地方多背一个概念。
 */
@Singleton
class LocalProjectRepository @Inject constructor(
    private val paths: ProjectPaths,
    private val appFiles: AppFiles,
    private val contentSource: ContentSource,
    private val importer: MbmpkgImporter,
) : ProjectRepository {

    /** 图层配置的写回入口；路径由 [ProjectPaths] 决定，单独建一份不必进 DI。 */
    private val layersStore: LayersJsonStore = LayersJsonStore(paths.layersJson)

    override suspend fun loadProject(): ProjectLoadResult = withContext(Dispatchers.IO) {
        if (!paths.layersJson.isFile) {
            return@withContext ProjectLoadResult.Empty
        }
        if (!paths.geodatabase.isFile) {
            return@withContext ProjectLoadResult.Failed(ProjectError.NoGeodatabase)
        }
        // 读坏了先回滚到上一份备份：备份机制存在的意义就是这一刻。恢复成功后按新内容再解一次；
        // 备份也坏/不存在才把错误交给界面。注意恢复就是用备份内容覆盖当前文件（不另存坏文件），
        // 坏文件靠已有的 .bak 保留下来——那些备份就是历史版本。
        if (LayersCodec.decode(paths.layersJson) is LayersDecodeResult.Failure) {
            Timber.w("layers.json 解析失败，尝试回滚到最近的备份")
            layersStore.restoreLatestBackup()
        }
        val project = when (val decoded = LayersCodec.decode(paths.layersJson)) {
            is LayersDecodeResult.Success -> decoded.project
            is LayersDecodeResult.Failure -> {
                return@withContext ProjectLoadResult.Failed(
                    ProjectError.LayersDecode(decoded.error.userMessage()),
                )
            }
        }
        // A6 起 layers.json 是图层配置的唯一来源：可见性、顺序、分组、视点、选中都从它读，
        // 不再有“移动端偏好覆盖文件”这一层（用户 2026-12-06 裁决 Q14）
        val entries = project.layers.mapNotNull { info ->
            val id = info.sourceName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            LayerEntry(id = LayerId(id), info = info, visible = info.layerVisible)
        }
        if (entries.size != project.layers.size) {
            Timber.w("有 %d 个图层缺 SourceName，已跳过", project.layers.size - entries.size)
        }
        ProjectLoadResult.Loaded(
            ProjectState(
                packageName = readPackageName(),
                layers = entries,
                selectedIndex = if (project.selectedIndex in entries.indices) project.selectedIndex else -1,
                viewpoint = project.mapViewExtent,
                warnings = project.warnings,
                source = ProjectSource.Restored,
            ),
        )
    }

    /**
     * 导入 `.mbmpkg`：拷贝源文件到临时目录 → 校验并解包 → 原子替换 → 回读。
     *
     * 两条入口（SAF 的 uri、收件箱里的文件）只差“字节怎么读进来”，之后完全同一条管线，
     * 所以先统一复制成一份临时包文件。[onProgress] 直接透传给 [MbmpkgImporter]，
     * 再在两端补上 COPYING 与 LOADING；失败返回值与回滚语义跟以前一模一样，这一层只加上报。
     */
    override suspend fun importPackage(
        source: ImportSource,
        onProgress: (ImportProgress) -> Unit,
    ): ImportResult = withContext(Dispatchers.IO) {
        paths.ensure()
        val temp = File(paths.importTmpRoot, "incoming-${UUID.randomUUID()}.mbmpkg")
        try {
            val packageName = when (source) {
                is ImportSource.Picked -> {
                    val name = copyPicked(source, temp, onProgress)
                    if (name == null) {
                        return@withContext ImportResult.Failed(
                            ProjectError.ReplaceFailed("无法读取所选文件"),
                        )
                    }
                    name
                }

                is ImportSource.Inbox -> {
                    val name = copyInbox(source, temp, onProgress)
                    if (name == null) {
                        return@withContext ImportResult.Failed(ProjectError.InboxFileMissing)
                    }
                    name
                }
            }
            val importError = importer.import(temp, packageName, onProgress)
            if (importError != null) {
                return@withContext ImportResult.Failed(importError)
            }
        } catch (e: Exception) {
            Timber.w(e, "导入时复制文件失败")
            return@withContext ImportResult.Failed(
                ProjectError.ReplaceFailed(e.message ?: e::class.java.simpleName),
            )
        } finally {
            // 临时包只是“把字节搬进私有目录”的中转：MbmpkgImporter 已经把它解开、工程落到
            // data/project/ 了，留着只会白占一份包大小的空间（大包动辄上百 MB）
            temp.delete()
        }
        // 回读没有字节口径，只能报不确定进度；界面看到 LOADING 才知道“文件都搬完了，正在打开”
        onProgress(ImportProgress(ImportStage.LOADING))
        when (val loaded = loadProject()) {
            is ProjectLoadResult.Loaded -> {
                // 回读成功才丢回滚点：否则“替换成功但读不出来”会让旧工程也一起消失
                importer.commitImport()
                ImportResult.Success(loaded.state.copy(source = ProjectSource.Imported))
            }

            is ProjectLoadResult.Failed -> {
                importer.rollbackImport()
                ImportResult.Failed(loaded.error)
            }

            ProjectLoadResult.Empty -> {
                importer.rollbackImport()
                ImportResult.Failed(
                    ProjectError.ReplaceFailed("导入后读不到工程文件"),
                )
            }
        }
    }

    override suspend fun applyLayerPatches(patches: List<LayersJsonPatcher.Patch>): Boolean =
        withContext(Dispatchers.IO) {
            try {
                layersStore.apply(patches)
            } catch (e: Exception) {
                // 写回失败不能让界面停在“看起来改了”的状态：调用方拿到 false 会回滚本地状态
                Timber.w(e, "图层配置写回失败（%d 条指令）", patches.size)
                false
            }
        }

    /**
     * 系统文件选择器给的 uri：复制到临时文件，打不开返回 null（文件被删、权限被撤）。
     *
     * SAF 的 content uri 一般查不到大小（`OpenableColumns.SIZE` 经常是 null，为它多开一次
     * 流也不划算），所以这一路的 totalBytes 恒为 0，界面按不确定进度显示，不假装 0%。
     */
    private fun copyPicked(
        source: ImportSource.Picked,
        temp: File,
        onProgress: (ImportProgress) -> Unit,
    ): String? {
        val input = contentSource.open(source.uri) ?: return null
        input.use { copyInto(input = it, temp = temp, total = null, onProgress = onProgress) }
        return packageNameOf(source.displayName ?: temp.name)
    }

    /**
     * 收件箱来源：文件已经在应用私有目录里，能直接拿到大小，所以这一路是确定进度。
     *
     * 仍然先复制到 `import-tmp` 再交给导入器，而不是直接把收件箱里的文件交出去：
     * 收件箱是 FTP 的读写目录，传入方随时可能删改它，而导入要反复读同一个 zip；
     * 而且导入结束要删的只能是我们自己造的中转副本，绝不能删到用户刚上传的原件。
     */
    private fun copyInbox(
        source: ImportSource.Inbox,
        temp: File,
        onProgress: (ImportProgress) -> Unit,
    ): String? {
        val file = InboxNames.existingFile(appFiles.inbox, source.fileName) ?: return null
        file.inputStream().use {
            copyInto(input = it, temp = temp, total = file.length(), onProgress = onProgress)
        }
        return packageNameOf(source.fileName)
    }

    /**
     * 包名取文件名去掉扩展名；剥不出名字（`.mbmpkg` 这种）就退回整个文件名，
     * 不要返回 null——那会把“名字不好看”误报成“文件已不在”。
     */
    private fun packageNameOf(fileName: String): String =
        fileName.substringBeforeLast('.').ifBlank { fileName }

    /**
     * 把 [input] 整个写进 [temp]，按累计字节上报 [ImportStage.COPYING]。
     *
     * [total] 为 null 表示源头大小未知（SAF 常见）：此时 totalBytes 恒为 0，
     * `ImportProgress.fraction` 返回 null，界面退化成不确定进度条而不是停在 0%。
     */
    private fun copyInto(
        input: InputStream,
        temp: File,
        total: Long?,
        onProgress: (ImportProgress) -> Unit,
    ) {
        val totalBytes = total?.coerceAtLeast(0L) ?: 0L
        var done = 0L
        var reported = 0L
        temp.outputStream().use { output ->
            val buffer = ByteArray(COPY_BUFFER_SIZE)
            var read = input.read(buffer)
            while (read >= 0) {
                output.write(buffer, 0, read)
                done += read
                // 与解包同一个口径：同阶段内 doneBytes 只前进，且按 64 KiB 节流
                if (done - reported >= PROGRESS_STEP_BYTES) {
                    reported = done
                    onProgress(ImportProgress(ImportStage.COPYING, done, totalBytes))
                }
                read = input.read(buffer)
            }
        }
        // 复制完补报一次：界面靠它确认 COPYING 结束（最后一块往往凑不满 64 KiB）
        onProgress(ImportProgress(ImportStage.COPYING, done, totalBytes))
    }

    private fun readPackageName(): String {
        val fallback = "工程"
        if (!paths.metaFile.isFile) {
            return fallback
        }
        return try {
            val root = Json.parseToJsonElement(paths.metaFile.readText(Charsets.UTF_8)) as? JsonObject
            (root?.get("packageName") as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() } ?: fallback
        } catch (e: Exception) {
            Timber.w(e, "工程元数据损坏")
            fallback
        }
    }

    private companion object {
        /** 复制用的读块大小；与 [PROGRESS_STEP_BYTES] 取值一致，等于每块报一次。 */
        const val COPY_BUFFER_SIZE: Int = 64 * 1024

        /** 复制阶段的上报步长，语义同解包：既看得出在动，又不至于刷爆界面。 */
        const val PROGRESS_STEP_BYTES: Long = 64L * 1024
    }
}


