package com.fshake.mapboard.data.settings

import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.CustomBasemap
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.SpeedUnit
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** 设置读写：默认值、往返、非法值回落、未知键保留。 */
class SettingsStoreTest {

    @TempDir
    lateinit var temp: File

    private fun store(name: String = "settings.json") = SettingsStore(File(temp, name))

    @Test
    fun missingFileGivesDefaults() {
        assertEquals(MapSettings.DEFAULT, store().read())
    }

    @Test
    fun roundTrip() {
        val store = store()
        val settings = MapSettings(
            canRotate = true,
            tileCacheEnabled = false,
            tileCacheLimitMb = 128,
            maxScale = 500.0,
            speedUnit = SpeedUnit.METERS_PER_SECOND,
            selectedBasemap = BasemapRef(BasemapKind.Custom, "custom-2"),
            customBasemaps = listOf(
                CustomBasemap("custom-1", "我的瓦片", "https://x/{z}/{x}/{y}.png"),
                CustomBasemap("custom-2", "备用", "https://y/{z}/{x}/{y}.png"),
            ),
        )

        store.write(settings)

        assertEquals(settings, store.read())
        // 单独再断一次单位：整个 MapSettings 相等时，单位映射反了也能被别的字段盖过去
        assertEquals(SpeedUnit.METERS_PER_SECOND, store.read().speedUnit)
    }

    @Test
    fun speedUnitDefaultsToKilometersPerHourWhenKeyIsMissing() {
        val file = File(temp, "no-unit.json")
        file.writeText("""{"canRotate":true}""", Charsets.UTF_8)

        assertEquals(SpeedUnit.KILOMETERS_PER_HOUR, SettingsStore(file).read().speedUnit)
    }

    @Test
    fun unknownSpeedUnitFallsBackToKilometersPerHour() {
        val file = File(temp, "bad-unit.json")
        file.writeText("""{"speedUnit":"mps "}""", Charsets.UTF_8)

        assertEquals(
            SpeedUnit.KILOMETERS_PER_HOUR,
            SettingsStore(file).read().speedUnit,
            "认不出的值要退回默认，不能静默当成 m/s",
        )
    }

    @Test
    fun invalidValuesFallBackToDefaults() {
        val file = File(temp, "bad.json")
        file.writeText(
            """{"canRotate":"是","tileCacheLimitMb":0,"maxScale":-5,"selectedBasemap":{"kind":"custom","id":""}}""",
            Charsets.UTF_8,
        )

        val settings = SettingsStore(file).read()

        assertEquals(MapSettings.DEFAULT.canRotate, settings.canRotate)
        assertEquals(MapSettings.DEFAULT.tileCacheLimitMb, settings.tileCacheLimitMb)
        assertEquals(MapSettings.DEFAULT.maxScale, settings.maxScale)
        assertEquals(BasemapRef.DEFAULT, settings.selectedBasemap)
    }

    @Test
    fun unknownKeysArePreserved() {
        val file = File(temp, "settings.json")
        file.writeText("""{"version":1,"futureFlag":true}""", Charsets.UTF_8)

        SettingsStore(file).write(MapSettings(canRotate = true))

        assertTrue(file.readText(Charsets.UTF_8).contains("futureFlag"))
    }

    @Test
    fun layoutIncompleteCustomEntryIsDropped() {
        val file = File(temp, "settings.json")
        file.writeText(
            """{"customBasemaps":[{"id":"custom-1","name":"没地址"},{"id":"custom-2","name":"好","urlTemplate":"https://x/{z}/{x}/{y}"}]}""",
            Charsets.UTF_8,
        )

        val settings = SettingsStore(file).read()

        assertEquals(listOf("custom-2"), settings.customBasemaps.map { it.id })
    }
}
