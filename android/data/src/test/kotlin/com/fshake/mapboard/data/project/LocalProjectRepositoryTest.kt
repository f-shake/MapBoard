package com.fshake.mapboard.data.project

import com.fshake.mapboard.data.AppFiles
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.domain.model.ImportStage
import com.fshake.mapboard.domain.prefs.LayerPrefs
import com.fshake.mapboard.domain.repo.ImportResult
import com.fshake.mapboard.domain.repo.ProjectLoadResult
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/**
 * 工程读取：layers.json 解码、偏好合并、缺库/坏文件、导入后回读。
 */
class LocalProjectRepositoryTest {

    @TempDir
    lateinit var temp: File

    private val layersJson = """
        {"MapViewExtentJson":"{\"xmin\":1,\"ymin\":2,\"xmax\":3,\"ymax\":4,\"spatialReference\":{\"wkid\":102100}}",
         "SelectedIndex":1,
         "Layers":[
           {"Name":"上层","SourceName":"T1","LayerVisible":true,"Group":"甲"},
           {"Name":"下层","SourceName":"T2","LayerVisible":false,"Group":"甲"}
         ]}
    """.trimIndent()

    private fun paths(): ProjectPaths =
        ProjectPaths(File(temp, "data"), File(temp, "prefs")).apply { ensure() }

    private fun repository(contentSource: ContentSource = ContentSource { null }): LocalProjectRepository {
        val paths = paths()
        return LocalProjectRepository(
            paths = paths,
            appFiles = AppFiles(File(temp, "files")),
            prefsStore = LayerPrefsStore(paths.layerPrefsFile),
            contentSource = contentSource,
            importer = MbmpkgImporter(paths),
        )
    }

    private fun writeProject() {
        val paths = paths()
        paths.root.mkdirs()
        paths.layersJson.writeText(layersJson, Charsets.UTF_8)
        paths.geodatabase.writeBytes(ByteArray(16))
    }

    @Test
    fun loadsProjectWithMergedPreferences() = runBlocking {
        writeProject()
        LayerPrefsStore(paths().layerPrefsFile).write(LayerPrefs(layers = mapOf("T1" to false)))

        val result = repository().loadProject()

        val state = (result as ProjectLoadResult.Loaded).state
        assertEquals(2, state.layers.size)
        assertFalse(state.layers.first { it.id.value == "T1" }.visible)
        assertFalse(state.layers.first { it.id.value == "T2" }.visible)
        assertEquals(1, state.selectedIndex)
    }

    @Test
    fun missingLayersJsonMeansEmpty() = runBlocking {
        val result = repository().loadProject()

        assertTrue(result is ProjectLoadResult.Empty)
    }

    @Test
    fun missingGeodatabaseIsFailure() = runBlocking {
        val paths = paths()
        paths.root.mkdirs()
        paths.layersJson.writeText(layersJson, Charsets.UTF_8)

        val result = repository().loadProject()

        assertTrue(result is ProjectLoadResult.Failed)
    }

    @Test
    fun corruptLayersJsonIsFailure() = runBlocking {
        val paths = paths()
        paths.root.mkdirs()
        paths.layersJson.writeText("""{"Layers":"坏"}""", Charsets.UTF_8)
        paths.geodatabase.writeBytes(ByteArray(1))

        val result = repository().loadProject()

        assertTrue(result is ProjectLoadResult.Failed)
    }

    @Test
    fun importThroughContentSourceSucceeds() = runBlocking {
        val zip = File(temp, "示例包.mbmpkg")
        ZipOutputStream(zip.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("layers.json"))
            out.write(layersJson.toByteArray(Charsets.UTF_8))
            out.closeEntry()
            out.putNextEntry(ZipEntry("layers.geodatabase"))
            out.write(ByteArray(32))
            out.closeEntry()
        }
        val repo = repository(ContentSource { FileInputStream(zip) })

        val result = repo.importPackage(ImportSource.Picked("content://test/1", "示例包.mbmpkg"))

        val state = (result as ImportResult.Success).state
        assertEquals("示例包", state.packageName)
        assertEquals(2, state.layers.size)
    }

    @Test
    fun prefsRoundTrip() = runBlocking {
        writeProject()
        val repo = repository()
        val prefs = LayerPrefs(
            layers = mapOf("T1" to false),
            expandedGroups = setOf("甲"),
            selectedIndex = 1,
            selectedLayerId = "T2",
        )

        repo.savePrefs(prefs)

        assertEquals(prefs.layers, repo.loadPrefs().layers)
        assertEquals(prefs.expandedGroups, repo.loadPrefs().expandedGroups)
        assertEquals("T2", repo.loadPrefs().selectedLayerId)
    }

    // ---- 收件箱来源：与 SAF 那条入口共用同一条管线，只差“字节从哪读” ----

    @Test
    fun importFromInboxSucceeds() = runBlocking {
        createPackage("inbox/board.mbmpkg")

        val result = repository().importPackage(ImportSource.Inbox("board.mbmpkg"))

        val state = (result as ImportResult.Success).state
        assertEquals("board", state.packageName)
        assertEquals(2, state.layers.size)
    }

    @Test
    fun importFromInboxAcceptsDoubleDotInsideName() = runBlocking {
        // 回归：名字里带 ".." 的文件一度被当成路径逃逸，永远报“文件已经不在了”
        createPackage("inbox/a..b.mbmpkg")

        val result = repository().importPackage(ImportSource.Inbox("a..b.mbmpkg"))

        assertEquals("a..b", (result as ImportResult.Success).state.packageName)
    }

    @Test
    fun importFromInboxReportsMissingFile() = runBlocking {
        val result = repository().importPackage(ImportSource.Inbox("gone.mbmpkg"))

        assertEquals(ImportResult.Failed(ProjectError.InboxFileMissing), result)
    }

    @Test
    fun importFromInboxRejectsPathTraversal() = runBlocking {
        // 收件箱外的同名文件在，也不能被这条路径读到
        createPackage("outside.mbmpkg")

        val result = repository().importPackage(ImportSource.Inbox("../outside.mbmpkg"))

        assertEquals(ImportResult.Failed(ProjectError.InboxFileMissing), result)
    }

    @Test
    fun importFromInboxReportsCopyingBeforeInspecting() = runBlocking {
        createPackage("inbox/order.mbmpkg")
        val stages = mutableListOf<ImportStage>()

        repository().importPackage(ImportSource.Inbox("order.mbmpkg")) { stages += it.stage }

        // 枚举顺序就是推进顺序：先落成真文件才校验得动 zip，所以 COPYING 必须排在
        // INSPECTING 前面；这条挡住“阶段文案往回退一格”那类回归
        assertEquals(ImportStage.COPYING, stages.first())
        assertTrue(stages.contains(ImportStage.INSPECTING), "校验阶段不能被跳过")
        val order = stages.map { it.ordinal }
        assertEquals(order.sorted(), order, "阶段不能倒退")
    }

    /** 在 `files/<relative>` 造一个最小可用包（layers.json + layers.geodatabase）。 */
    private fun createPackage(relative: String): File {
        val file = File(temp, "files/$relative")
        file.parentFile?.mkdirs()
        ZipOutputStream(file.outputStream()).use { out ->
            out.putNextEntry(ZipEntry("layers.json"))
            out.write(layersJson.toByteArray(Charsets.UTF_8))
            out.closeEntry()
            out.putNextEntry(ZipEntry("layers.geodatabase"))
            out.write(ByteArray(32))
            out.closeEntry()
        }
        return file
    }
}
