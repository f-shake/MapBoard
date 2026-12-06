package com.fshake.mapboard.data.export

import com.arcgismaps.LoadStatus
import com.arcgismaps.data.Feature
import com.arcgismaps.data.QueryParameters
import com.arcgismaps.geometry.SpatialReference
import com.fshake.mapboard.contract.export.AttributeCsvWriter
import com.fshake.mapboard.contract.export.GeoJsonFeature
import com.fshake.mapboard.contract.export.GeoJsonGeometry
import com.fshake.mapboard.contract.export.GeoJsonWriter
import com.fshake.mapboard.data.map.MapRuntime
import com.fshake.mapboard.data.project.ProjectPaths
import com.fshake.mapboard.data.util.AtomicFile
import com.fshake.mapboard.domain.attribute.AttributeFieldResolver
import com.fshake.mapboard.domain.attribute.AttributeValueFormatter
import com.fshake.mapboard.domain.model.AttributeField
import com.fshake.mapboard.domain.model.LayerEntry
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.repo.ExportRepository
import com.fshake.mapboard.domain.repo.ExportResult
import java.io.BufferedWriter
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 导出到`files/exports/`。
 *
 * 三条纪律：
 * - **Esri 的表与图层只在主线程碰**：取数在主线程分块做，拼文本与写盘切到 IO；
 * - **分块**：一页 [CHUNK] 条，边取边写，不在内存里攒出整层的行（27 张表、单表上万点时直接 OOM）；
 * - **`.mbmpkg` 先关库**：库开着时 `-wal`/`-shm` 里的改动还没落进主库文件，直接拷会导出缺数据的包。
 *
 * 文件名带时间戳，重复导出不互相覆盖。
 */
@Singleton
class ExportRepositoryImpl @Inject constructor(
    private val runtime: MapRuntime,
    private val exportsDir: File,
    private val paths: ProjectPaths,
) : ExportRepository {

    /** GeoJSON 固定 WGS84（RFC 7946）。 */
    private val wgs84 = SpatialReference.wgs84()

    override suspend fun exportAttributeCsv(layerId: LayerId, where: String?): ExportResult {
        val prepared = prepare(layerId) { it }
        if (prepared is Prepared.Failed) {
            return ExportResult.Failed(prepared.message)
        }
        val ready = prepared as Prepared.Ok
        if (ready.fields.isEmpty()) {
            return ExportResult.Failed("这个图层没有可导出的字段")
        }
        val file = File(exportsDir, fileNameOf(ready.entry.displayName, "csv"))
        // 先写临时文件再改名：进程中途被杀不会留下半截 CSV 被当成可用导出
        val temp = File(exportsDir, file.name + ".tmp")
        var count = 0
        try {
            withContext(Dispatchers.IO) {
                FileOutputStreamWriter(temp).use { writer ->
                    writer.line(AttributeCsvWriter.header(ready.fields.map { it.displayName }))
                    count = forEachChunk(layerId, where, withGeometry = false) { features ->
                        // 一页拼一次文本再一次写盘：逐行切线程的代价比拼字符串大得多
                        val text = buildString {
                            features.forEach { feature ->
                                val cells = ready.fields.map { field ->
                                    AttributeValueFormatter.format(feature.attributes[field.name])
                                }
                                append(AttributeCsvWriter.row(cells, ready.fields.size))
                            }
                        }
                        withContext(Dispatchers.IO) { writer.raw(text) }
                        features.size
                    }
                }
            }
            if (count > 0) {
                withContext(Dispatchers.IO) { renameOrFail(temp, file) }
            }
        } catch (e: Exception) {
            Timber.w(e, "导出 CSV 失败")
            temp.delete()
            return ExportResult.Failed(e.message ?: "写入失败")
        }
        if (count == 0) {
            temp.delete()
            return ExportResult.Failed("没有可导出的数据")
        }
        return ExportResult.Exported(file.absolutePath, count)
    }

    override suspend fun exportLayerGeoJson(layerId: LayerId, where: String?): ExportResult {
        val prepared = prepare(layerId) { it }
        if (prepared is Prepared.Failed) {
            return ExportResult.Failed(prepared.message)
        }
        val ready = prepared as Prepared.Ok
        val file = File(exportsDir, fileNameOf(ready.entry.displayName, "geojson"))
        val temp = File(exportsDir, file.name + ".tmp")
        var count = 0
        try {
            withContext(Dispatchers.IO) {
                FileOutputStreamWriter(temp).use { writer ->
                    writer.raw("{\n  \"type\": \"FeatureCollection\",\n  \"features\": [\n")
                    count = forEachChunk(layerId, where, withGeometry = true) { features ->
                        var appended = 0
                        val text = buildString {
                            features.forEach { feature ->
                                val geometry = feature.geometry?.toGeoJson() ?: return@forEach
                                val properties = ready.fields.associate { field ->
                                    field.displayName to AttributeValueFormatter.format(feature.attributes[field.name])
                                }
                                if (count + appended > 0) append(",\n")
                                append(GeoJsonWriter.featureJson(GeoJsonFeature(properties, geometry)))
                                appended += 1
                            }
                        }
                        if (text.isNotEmpty()) {
                            withContext(Dispatchers.IO) { writer.raw(text) }
                        }
                        // 只数真正写进文件的要素：几何转换失败（空段、环点数不足）的不算
                        appended
                    }
                    withContext(Dispatchers.IO) { writer.raw("\n  ]\n}\n") }
                }
            }
            if (count > 0) {
                withContext(Dispatchers.IO) { renameOrFail(temp, file) }
            }
        } catch (e: Exception) {
            Timber.w(e, "导出 GeoJSON 失败")
            temp.delete()
            return ExportResult.Failed(e.message ?: "写入失败")
        }
        if (count == 0) {
            temp.delete()
            return ExportResult.Failed("没有可导出的数据")
        }
        return ExportResult.Exported(file.absolutePath, count)
    }

    /**
     * 打 `.mbmpkg`：先让运行时关掉地数据库（把 `-wal` 收进主库），再流式写 zip。
     *
     * 关库期间地图会短暂空一下；重新打开由 [MapRuntime.withGeodatabaseClosed] 的 finally 负责，
     * 所以这里只关心“文件写得对不对”。
     */
    override suspend fun exportProjectPackage(): ExportResult {
        val json = paths.layersJson
        val gdb = paths.geodatabase
        if (!json.isFile || !gdb.isFile) {
            return ExportResult.Failed("工程文件不完整")
        }
        val file = File(exportsDir, "地图包-" + stamp() + ".mbmpkg")
        var written = false
        val closed = runtime.withGeodatabaseClosed {
            written = withContext(Dispatchers.IO) { writePackage(file, json, gdb) }
        }
        if (!closed) {
            return ExportResult.Failed("当前没有已加载的地图包")
        }
        if (!written) {
            return ExportResult.Failed("地图数据正在使用，稍后再试")
        }
        return ExportResult.Exported(file.absolutePath, 1)
    }

    private fun writePackage(target: File, json: File, gdb: File): Boolean {
        val temp = File(target.parentFile, target.name + ".tmp")
        return try {
            java.util.zip.ZipOutputStream(temp.outputStream().buffered()).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry(json.name))
                json.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                zip.putNextEntry(java.util.zip.ZipEntry(gdb.name))
                gdb.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
            renameOrFail(temp, target)
            true
        } catch (e: Exception) {
            Timber.w(e, "地图包导出失败")
            // 删的是临时文件：留一个 `.tmp` 在导出目录里只会让用户以为导出成功了
            temp.delete()
            false
        }
    }

    // ---- 内部工具 ----

    private sealed interface Prepared {
        data class Ok(val entry: LayerEntry, val fields: List<AttributeField>) : Prepared

        data class Failed(val message: String) : Prepared
    }

    private suspend fun prepare(
        layerId: LayerId,
        unused: (LayerEntry) -> LayerEntry,
    ): Prepared = withContext(Dispatchers.Main) {
        val entry = runtime.entries()[layerId.value] ?: return@withContext Prepared.Failed("图层不存在")
        val table = runtime.tableFor(layerId) ?: return@withContext Prepared.Failed("图层没有可导出的表")
        if (table.loadStatus.value != LoadStatus.Loaded) {
            val loaded = table.load()
            if (loaded.isFailure) {
                return@withContext Prepared.Failed(loaded.exceptionOrNull()?.message ?: "表加载失败")
            }
        }
        val fields = AttributeFieldResolver.resolve(entry.info.fields, runtime.tableFields(layerId).orEmpty())
        Prepared.Ok(entry, fields)
    }

    /**
     * 分块遍历：每页 [CHUNK] 条，[consume] 返回这一页真正写出的条数。
     *
     * Esri 的 `resultOffset` 分页在主线程上做（表对象不属于 IO 线程），拼文本与写盘由
     * [consume] 内部自己切线程。
     */
    private suspend fun forEachChunk(
        layerId: LayerId,
        where: String?,
        withGeometry: Boolean,
        consume: suspend (List<Feature>) -> Int,
    ): Int = withContext(Dispatchers.Main) {
        val table = runtime.tableFor(layerId) ?: return@withContext 0
        var offset = 0
        var total = 0
        while (true) {
            val params = QueryParameters().apply {
                if (!where.isNullOrBlank()) whereClause = where
                returnGeometry = withGeometry
                resultOffset = offset
                maxFeatures = CHUNK
            }
            val result = table.queryFeatures(params).getOrElse { error ->
                Timber.w(error, "导出分页查询失败")
                return@withContext total
            }
            val features = result.iterator().asSequence().toList()
            if (features.isEmpty()) {
                return@withContext total
            }
            total += consume(features)
            if (features.size < CHUNK) {
                return@withContext total
            }
            offset += CHUNK
        }
        @Suppress("UNREACHABLE_CODE")
        total
    }

    /** 临时文件改名成目标；跨卷或已存在时先删目标再改名。 */
    private fun renameOrFail(temp: File, target: File) {
        if (!temp.renameTo(target)) {
            target.delete()
            if (!temp.renameTo(target)) {
                throw java.io.IOException("无法写出导出文件：" + target.name)
            }
        }
    }

    /** 逐行写文件的薄封装：CSV 与 GeoJSON 共用。 */
    private class FileOutputStreamWriter(file: File) : AutoCloseable {
        private val writer: BufferedWriter = file.bufferedWriter(Charsets.UTF_8)

        fun line(text: String) {
            writer.write(text)
        }

        fun raw(text: String) {
            writer.write(text)
        }

        override fun close() {
            writer.flush()
            writer.close()
        }
    }

    private fun stamp(): String = LocalDateTime.now().format(STAMP)

    private fun fileNameOf(layerName: String, extension: String): String {
        // 文件名里不能有路径分隔符；图层名允许中文，保留
        val safe = layerName.replace(Regex("""[\\/:*?"<>|]"""), "_")
        return "$safe-${stamp()}.$extension"
    }

    /**
     * Esri 几何 → GeoJSON 几何。
     *
     * 坐标统一取 WGS84：图层数据在 Web Mercator 里，`projectOrNull` 一次转好；
     * 面只写外环（内环当前图层包里没有，出现时按外环处理而不是丢要素）。
     */
    private fun com.arcgismaps.geometry.Geometry.toGeoJson(): GeoJsonGeometry? =
        when (val projected = com.arcgismaps.geometry.GeometryEngine.projectOrNull(this, wgs84)) {
            is com.arcgismaps.geometry.Point ->
                GeoJsonGeometry.Point(projected.x, projected.y)

            is com.arcgismaps.geometry.Polyline -> {
                // 多部件折线必须写成 MultiLineString：只取第一段会静默丢几何，
                // 拼成一条 LineString 会在两段之间凭空画一条直线
                val lines = projected.parts.map { part -> part.toLine() }.filter { it.size >= 2 }
                when (lines.size) {
                    0 -> null
                    1 -> GeoJsonGeometry.LineString(lines.single())
                    else -> GeoJsonGeometry.MultiLineString(lines)
                }
            }

            is com.arcgismaps.geometry.Polygon ->
                projected.parts.firstOrNull()?.let { part ->
                    val ring = part.toLine()
                    if (ring.size < 3) null else GeoJsonGeometry.Polygon(listOf(ring))
                }

            else -> null
        }

    /** 把一段曲率段摊平成“起点…终点”的坐标序列（GeoJSON 不认 ArcGIS 的曲线段）。 */
    private fun com.arcgismaps.geometry.Part.toLine(): List<Pair<Double, Double>> =
        map { it.startPoint.x to it.startPoint.y } + listOf(last().endPoint.x to last().endPoint.y)

    private companion object {
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")

        /** 每页条数：太大吃内存，太小查询往返多。 */
        const val CHUNK = 2000
    }
}



