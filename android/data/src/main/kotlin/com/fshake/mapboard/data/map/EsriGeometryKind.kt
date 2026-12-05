package com.fshake.mapboard.data.map

import com.arcgismaps.geometry.GeometryType
import com.fshake.mapboard.domain.model.GeometryKind

/**
 * Esri 几何类型 → 领域枚举。只有这里认识 `GeometryType`，规划器只认 [GeometryKind]。
 */
object EsriGeometryKind {

    fun of(type: GeometryType?): GeometryKind = when (type) {
        GeometryType.Point, GeometryType.Multipoint -> GeometryKind.POINT
        GeometryType.Polyline -> GeometryKind.LINE
        GeometryType.Polygon -> GeometryKind.POLYGON
        else -> GeometryKind.UNKNOWN
    }
}
