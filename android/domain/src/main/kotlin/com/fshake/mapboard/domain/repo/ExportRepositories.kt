package com.fshake.mapboard.domain.repo

import com.fshake.mapboard.domain.model.LayerId

/** 导出结果：成功时给出落盘路径与行数，失败给用户能读的原因。 */
sealed interface ExportResult {
    data class Exported(val path: String, val rowCount: Int) : ExportResult

    data class Failed(val message: String) : ExportResult
}

/**
 * 把图层数据导出成文件。
 *
 * 只做“生成文件”，不做分享或选择目录：选路径是界面的活，分享走系统的`ACTION_SEND`。
 * CSV 与 GeoJSON 分开两个方法而不是一个带枚举：两者的查询参数不同（一个不要几何），
 * 混在一起会让“要不要取几何”变成一个容易传错的布尔。
 */
interface ExportRepository {

    /** 导出一个图层的属性表（UTF-8 BOM，Excel 直接打开不乱码）。 */
    suspend fun exportAttributeCsv(layerId: LayerId, where: String? = null): ExportResult

    /** 导出一个图层为 GeoJSON（WGS84；点/线/面，多部件按多段写出）。 */
    suspend fun exportLayerGeoJson(layerId: LayerId, where: String? = null): ExportResult

    /**
     * 把整个工程打包成.mbmpkg（zip：layers.json + layers.geodatabase）。
     *
     * 这是桌面端“导入地图包”能直接吃的格式；顺序与文件名照桌面口径，
     * 否则桌面那边会当成坏包。
     */
    suspend fun exportProjectPackage(): ExportResult
}


