package com.fshake.mapboard.data.settings

import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.CustomBasemap
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.SpeedUnit
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
    fun scaleBarDefaultsToVisibleAndRoundTripsWhenHidden() {
        // 默认开：比例尺是地图的常驻参照，旧设置文件里没这个键时必须按“显示”处理
        assertTrue(MapSettings.DEFAULT.showScaleBar, "比例尺默认应显示")
        val oldFile = File(temp, "no-scale-bar.json")
        oldFile.writeText("""{"canRotate":true}""", Charsets.UTF_8)
        assertTrue(SettingsStore(oldFile).read().showScaleBar, "缺键时不能把比例尺关掉")

        val store = store()
        store.write(MapSettings(showScaleBar = false))
        assertFalse(store.read().showScaleBar, "关掉比例尺要能原样读回来")
    }

    @Test
    fun googleFusedLocationDefaultsToOffAndRoundTripsWhenEnabled() {
        // 默认关：关掉时定位完全走应用自己的 LocationManager，与 A9 行为一致；
        // 旧设置文件里没有这个键时必须按“关”处理，不能悄悄把所有人切到 GMS
        assertFalse(MapSettings.DEFAULT.useGoogleFusedLocation, "融合定位默认应关闭")
        val oldFile = File(temp, "no-google-fused.json")
        oldFile.writeText("""{"canRotate":true}""", Charsets.UTF_8)
        assertFalse(SettingsStore(oldFile).read().useGoogleFusedLocation, "缺键时不能默认打开融合定位")

        val store = store()
        store.write(MapSettings(useGoogleFusedLocation = true))
        assertTrue(store.read().useGoogleFusedLocation, "打开融合定位要能原样读回来")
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

    @Test
    fun recordParametersRoundTrip() {
        val store = store()
        val settings = MapSettings(
            keepScreenOn = true,
            exitWhenBackgrounded = true,
            minRecordDistanceMeters = 7,
            minRecordIntervalSeconds = 5,
            notificationIntervalSeconds = 3,
        )

        store.write(settings)

        assertEquals(settings, store.read())
    }

    @Test
    fun recordParametersDefaultWhenFilePredatesThem() {
        val file = File(temp, "old.json")
        // A6 及更早版本的设置文件里没有这五项
        file.writeText("""{"version":1,"canRotate":true}""", Charsets.UTF_8)

        val settings = SettingsStore(file).read()

        assertEquals(MapSettings.DEFAULT.keepScreenOn, settings.keepScreenOn, "屏幕常亮默认关")
        assertEquals(MapSettings.DEFAULT.exitWhenBackgrounded, settings.exitWhenBackgrounded)
        assertEquals(MapSettings.DEFAULT.minRecordDistanceMeters, settings.minRecordDistanceMeters)
        assertEquals(MapSettings.DEFAULT.minRecordIntervalSeconds, settings.minRecordIntervalSeconds)
        assertEquals(MapSettings.DEFAULT.notificationIntervalSeconds, settings.notificationIntervalSeconds)
    }

    @Test
    fun outOfRangeRecordParametersFallBackInsteadOfSilentlyClamping() {
        val file = File(temp, "range.json")
        file.writeText(
            """{"minRecordDistanceMeters":9999,"minRecordIntervalSeconds":0,"notificationIntervalSeconds":-3}""",
            Charsets.UTF_8,
        )

        val settings = SettingsStore(file).read()

        // 9999 米会让一颗点都落不下来：宁可回到默认 2 米，也不要“照写的跑”
        assertEquals(MapSettings.DEFAULT.minRecordDistanceMeters, settings.minRecordDistanceMeters)
        assertEquals(MapSettings.DEFAULT.minRecordIntervalSeconds, settings.minRecordIntervalSeconds)
        assertEquals(MapSettings.DEFAULT.notificationIntervalSeconds, settings.notificationIntervalSeconds)
    }
}
