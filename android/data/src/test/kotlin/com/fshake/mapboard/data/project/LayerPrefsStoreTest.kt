package com.fshake.mapboard.data.project

import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.domain.prefs.LayerPrefs
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** 偏好的读写：往返、未知键保留、损坏文件当空、坏值忽略。 */
class LayerPrefsStoreTest {

    @TempDir
    lateinit var temp: File

    private fun store() = LayerPrefsStore(File(temp, "layer-prefs.json"))

    @Test
    fun roundTrip() {
        val store = store()
        val prefs = LayerPrefs(
            layers = mapOf("T1" to true, "T2" to false),
            expandedGroups = setOf("POV"),
            viewpoint = MapViewExtent(1.0, 2.0, 3.0, 4.0, 102100, 3857),
            selectedIndex = 1,
            selectedLayerId = "T2",
        )

        store.write(prefs)

        assertEquals(prefs, store.read())
    }

    @Test
    fun unknownKeysArePreserved() {
        val file = File(temp, "layer-prefs.json")
        file.writeText("""{"version":1,"futureField":{"a":1},"layers":{}}""", Charsets.UTF_8)

        LayerPrefsStore(file).write(LayerPrefs(layers = mapOf("T1" to true)))

        val text = file.readText(Charsets.UTF_8)
        assertTrue(text.contains("futureField"))
        assertEquals(mapOf("T1" to true), LayerPrefsStore(file).read().layers)
    }

    @Test
    fun corruptFileFallsBackToEmpty() {
        val file = File(temp, "layer-prefs.json").apply { writeText("{不是 JSON") }

        assertEquals(LayerPrefs.EMPTY, LayerPrefsStore(file).read())
    }

    @Test
    fun malformedLayerValuesAreIgnored() {
        val file = File(temp, "layer-prefs.json")
            .apply { writeText("""{"layers":{"T1":true,"T2":"yes","T3":null}}""") }

        assertEquals(mapOf("T1" to true), LayerPrefsStore(file).read().layers)
    }

    @Test
    fun missingFileIsEmpty() {
        assertEquals(LayerPrefs.EMPTY, store().read())
    }
}
