package com.fshake.mapboard.data.project

import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.ProjectSource
import com.fshake.mapboard.domain.model.ProjectState
import com.fshake.mapboard.domain.prefs.LayerPrefs
import com.fshake.mapboard.domain.prefs.LayerPrefsMerger
import com.fshake.mapboard.domain.repo.ImportResult
import com.fshake.mapboard.domain.repo.ProjectLoadResult
import com.fshake.mapboard.domain.repo.ProjectRepository
import java.io.File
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
 */
@Singleton
class LocalProjectRepository @Inject constructor(
    private val paths: ProjectPaths,
    private val prefsStore: LayerPrefsStore,
    private val contentSource: ContentSource,
    private val importer: MbmpkgImporter,
) : ProjectRepository {

    override suspend fun loadProject(): ProjectLoadResult = withContext(Dispatchers.IO) {
        if (!paths.layersJson.isFile) {
            return@withContext ProjectLoadResult.Empty
        }
        if (!paths.geodatabase.isFile) {
            return@withContext ProjectLoadResult.Failed(ProjectError.NoGeodatabase)
        }
        val project = when (val decoded = LayersCodec.decode(paths.layersJson)) {
            is LayersDecodeResult.Success -> decoded.project
            is LayersDecodeResult.Failure -> {
                return@withContext ProjectLoadResult.Failed(
                    ProjectError.LayersDecode(decoded.error.userMessage()),
                )
            }
        }
        val prefs = prefsStore.read()
        val entries = LayerPrefsMerger.merge(project.layers, prefs)
        if (entries.size != project.layers.size) {
            Timber.w("有 %d 个图层缺 SourceName，已跳过", project.layers.size - entries.size)
        }
        ProjectLoadResult.Loaded(
            ProjectState(
                packageName = readPackageName(),
                layers = entries,
                selectedIndex = LayerPrefsMerger.resolveSelectedIndex(entries, prefs, project.selectedIndex),
                viewpoint = LayerPrefsMerger.resolveViewpoint(prefs, project.mapViewExtent),
                warnings = project.warnings,
                source = ProjectSource.Restored,
            ),
        )
    }

    override suspend fun importPackage(uri: String, displayName: String?): ImportResult =
        withContext(Dispatchers.IO) {
            paths.ensure()
            val temp = File(paths.importTmpRoot, "incoming-${UUID.randomUUID()}.mbmpkg")
            try {
                val stream = contentSource.open(uri)
                    ?: return@withContext ImportResult.Failed(
                        ProjectError.ReplaceFailed("无法读取所选文件"),
                    )
                stream.use { input ->
                    temp.outputStream().use { output -> input.copyTo(output) }
                }
                val name = (displayName ?: temp.name)
                    .substringBeforeLast('.')
                    .takeIf { it.isNotBlank() }
                importer.import(temp, name)?.let { return@withContext ImportResult.Failed(it) }
            } catch (e: Exception) {
                Timber.w(e, "导入时复制文件失败")
                return@withContext ImportResult.Failed(
                    ProjectError.ReplaceFailed(e.message ?: e::class.java.simpleName),
                )
            } finally {
                temp.delete()
            }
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

    override suspend fun loadPrefs(): LayerPrefs = withContext(Dispatchers.IO) { prefsStore.read() }

    override suspend fun savePrefs(prefs: LayerPrefs) = withContext(Dispatchers.IO) {
        try {
            prefsStore.write(prefs)
        } catch (e: Exception) {
            Timber.w(e, "偏好写入失败")
        }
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
}
