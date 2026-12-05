package com.fshake.mapboard.data.project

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

        val result = repo.importPackage("content://test/1", "示例包.mbmpkg")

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
}
