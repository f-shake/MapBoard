package com.fshake.mapboard.data.basemap

import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.tiles.TileUrlTemplate
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** 内置底图只有一条，且它必须就是默认值。 */
class BuiltinBasemapsTest {

    @Test
    fun onlyOneBuiltinExists() {
        assertEquals(1, BuiltinBasemaps.all.size)
    }

    @Test
    fun defaultRefPointsAtBuiltin() {
        assertEquals(BasemapKind.Builtin, com.fshake.mapboard.domain.model.BasemapRef.DEFAULT.kind)
        assertEquals(BuiltinBasemaps.ESRI_IMAGERY_ID, com.fshake.mapboard.domain.model.BasemapRef.DEFAULT.id)
    }

    @Test
    fun templateIsValid() {
        assertTrue(TileUrlTemplate.isValid(BuiltinBasemaps.ESRI_IMAGERY.urlTemplate))
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/14/6788/13500",
            TileUrlTemplate.parse(BuiltinBasemaps.ESRI_IMAGERY.urlTemplate)!!.url(14, 13500, 6788),
        )
    }
}
