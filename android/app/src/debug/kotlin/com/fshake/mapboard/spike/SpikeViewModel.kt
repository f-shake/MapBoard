package com.fshake.mapboard.spike

import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.arcgismaps.data.Feature
import com.arcgismaps.data.Geodatabase
import com.arcgismaps.geometry.SpatialReference
import com.arcgismaps.mapping.ArcGISMap
import com.arcgismaps.mapping.layers.FeatureLayer
import com.arcgismaps.mapping.view.DoubleXY
import com.arcgismaps.toolkit.geoviewcompose.MapViewProxy
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 地图探针的状态与动作（仅 debug）。
 *
 * 刻意“不抽象”：直接持有 [Geodatabase]、[ArcGISMap] 与 [FeatureLayer]，
 * 因为 A1 只回答“Esri Kotlin + Compose 能不能一起工作”，A2 才建 MapRuntime。
 * 用 ViewModel 而不是 remember 持有地图对象，是为了旋转屏幕后地图还在，
 * 从而观察 geoview-compose 的 viewpointPersistence 是否生效。
 */
class SpikeViewModel : ViewModel() {

    var status by mutableStateOf(SpikeStatus())
        private set

    /**
     * 空底图（Web Mercator）地图：先排除网络/瓦片/许可因素，只验证“库 + 矢量图层能不能画出来”。
     */
    val arcGISMap: ArcGISMap = ArcGISMap(SpatialReference.webMercator())

    private var databaseFile: File? = null
    private var geodatabase: Geodatabase? = null
    private var loadedLayers: List<FeatureLayer> = emptyList()

    private var loadJob: Job? = null
    private var identifyJob: Job? = null
    private var zoomJob: Job? = null

    private var currentScale: Double? = null
    private var loadMillis: Long? = null
    private var identifyMillis: Long? = null
    private var zoomMillis: Long? = null

    /**
     * 记录探针数据位置并把“是否存在”写进状态区；旋转后重复调用不会重置已有状态。
     */
    fun prepare(file: File) {
        if (databaseFile?.absolutePath == file.absolutePath) {
            return
        }
        databaseFile = file
        val (line, isError) = fileLine(file)
        status = status.copy(
            databaseLine = line,
            databaseIsError = isError,
            hints = if (isError) pushHints(file) else emptyList(),
        )
    }

    /**
     * 打开本地 geodatabase，取前 3 张要素表各建一个 FeatureLayer 并加载，然后挂到地图上。
     * 任何失败只写状态区，不抛异常、不崩溃。
     */
    fun openAndLoad() {
        val file = databaseFile ?: return
        if (loadJob?.isActive == true) {
            return
        }
        if (!file.isFile) {
            val (line, isError) = fileLine(file)
            status = status.copy(
                databaseLine = line,
                databaseIsError = isError,
                hints = pushHints(file),
            )
            return
        }
        loadJob = viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            status = status.copy(
                databaseLine = "打开中…（${file.absolutePath}）",
                databaseIsError = false,
                tableLine = "—",
                tableIsError = false,
                layerLine = "—",
                layerIsError = false,
                canZoom = false,
            )

            // Geodatabase.load() 是 suspend 且内部切线程，官方样例就是在主线程的 viewModelScope 里直接调用。
            val opened = Geodatabase(file.absolutePath)
            val loaded = opened.load()
            if (loaded.isFailure) {
                val message = loaded.exceptionOrNull()?.message ?: "未知错误"
                runCatching { opened.close() }
                // 失败时把之前打开的库也收掉，避免 hold 住文件
                this@SpikeViewModel.geodatabase?.let { runCatching { it.close() } }
                this@SpikeViewModel.geodatabase = null
                loadedLayers = emptyList()
                arcGISMap.operationalLayers.clear()
                loadMillis = SystemClock.elapsedRealtime() - startedAt
                status = status.copy(
                    databaseLine = "库文件打不开：$message",
                    databaseIsError = true,
                    tableLine = "—",
                    layerLine = "—",
                    canZoom = false,
                    timingLine = timingText(),
                )
                return@launch
            }

            val tables = opened.featureTables
            val chosen = tables.take(3)
            val created = chosen.map { table ->
                // 表名在库 load 之后即可用；图层名要等图层 load 完才可靠，所以失败信息用表名。
                table.tableName to FeatureLayer.createWithFeatureTable(table)
            }

            val successful = mutableListOf<FeatureLayer>()
            val failures = mutableListOf<String>()
            created.forEach { (tableName, layer) ->
                layer.load()
                    .onSuccess { successful += layer }
                    .onFailure { failures += "$tableName：${it.message ?: "未知错误"}" }
            }

            this@SpikeViewModel.geodatabase?.let { runCatching { it.close() } }
            this@SpikeViewModel.geodatabase = opened
            loadedLayers = successful
            arcGISMap.operationalLayers.clear()
            arcGISMap.operationalLayers.addAll(successful)

            val tableLine = if (tables.isEmpty()) {
                "0：这个库可能是空工程"
            } else {
                "${tables.size}（取前 ${chosen.size} 张）"
            }
            val layerLine = when {
                chosen.isEmpty() -> "0 / 0"
                failures.isEmpty() ->
                    "${successful.size} / ${chosen.size}（${successful.joinToString("、") { it.name }}）"
                else ->
                    "${successful.size} / ${chosen.size}（失败：${failures.joinToString("；")}）"
            }
            val (dbLine, dbError) = fileLine(file)
            loadMillis = SystemClock.elapsedRealtime() - startedAt
            status = status.copy(
                databaseLine = dbLine,
                databaseIsError = dbError,
                tableLine = tableLine,
                tableIsError = false,
                layerLine = layerLine,
                layerIsError = failures.isNotEmpty() || chosen.isEmpty(),
                canZoom = successful.isNotEmpty(),
                timingLine = timingText(),
            )
        }
    }

    /** 点地图：做一次 identifyLayers，把命中数与首个字段写进状态区。 */
    fun identify(proxy: MapViewProxy, screenCoordinate: DoubleXY, tolerance: Dp) {
        if (identifyJob?.isActive == true) {
            return
        }
        identifyJob = viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            proxy.identifyLayers(
                screenCoordinate = screenCoordinate,
                tolerance = tolerance,
                returnPopupsOnly = false,
                maximumResults = 1,
            ).onSuccess { results ->
                identifyMillis = SystemClock.elapsedRealtime() - startedAt
                val hits = results.sumOf { it.geoElements.size }
                val identifyLine = if (hits == 0) {
                    "无命中（${results.size} 个图层结果）"
                } else {
                    val first = results.firstOrNull { it.geoElements.isNotEmpty() }
                        ?.geoElements
                        ?.firstOrNull()
                    val field = (first as? Feature)?.attributes
                        ?.entries
                        ?.firstOrNull { it.value != null }
                    val detail = if (field == null) {
                        "首个要素无可用字段"
                    } else {
                        "首个：${field.key}=${field.value}"
                    }
                    "命中 $hits 个要素；$detail"
                }
                status = status.copy(
                    identifyLine = identifyLine,
                    identifyIsError = false,
                    timingLine = timingText(),
                )
            }.onFailure {
                identifyMillis = SystemClock.elapsedRealtime() - startedAt
                status = status.copy(
                    identifyLine = "identify 失败：${it.message ?: "未知错误"}",
                    identifyIsError = true,
                    timingLine = timingText(),
                )
            }
        }
    }

    /** 缩放到第 1 个已加载图层的 fullExtent（spike 的“一次缩放”）。 */
    fun zoomToFirstLayer(proxy: MapViewProxy) {
        if (zoomJob?.isActive == true) {
            return
        }
        val layer = loadedLayers.firstOrNull() ?: return
        // fullExtent 在图层 load 完成前可能是空的；用 runCatching 兜住，避免探针自己 NPE。
        val extent = runCatching { layer.fullExtent }.getOrNull()
        if (extent == null) {
            status = status.copy(scaleLine = "第 1 层还没有范围（加载未完成）", scaleIsError = true)
            return
        }
        zoomJob = viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            proxy.setViewpointGeometry(extent).onSuccess {
                zoomMillis = SystemClock.elapsedRealtime() - startedAt
                status = status.copy(scaleIsError = false, timingLine = timingText())
            }.onFailure {
                zoomMillis = SystemClock.elapsedRealtime() - startedAt
                status = status.copy(
                    scaleLine = "缩放失败：${it.message ?: "未知错误"}",
                    scaleIsError = true,
                    timingLine = timingText(),
                )
            }
        }
    }

    /** 以当前比例尺再放大 3 倍，验证 setViewpointScale 与比例尺回读。 */
    fun zoomIn(proxy: MapViewProxy) {
        val scale = currentScale
        if (scale == null) {
            status = status.copy(scaleLine = "还没取到比例尺，先做一次缩放", scaleIsError = true)
            return
        }
        if (zoomJob?.isActive == true) {
            return
        }
        zoomJob = viewModelScope.launch {
            val startedAt = SystemClock.elapsedRealtime()
            proxy.setViewpointScale(scale / 3.0).onSuccess {
                zoomMillis = SystemClock.elapsedRealtime() - startedAt
                status = status.copy(scaleIsError = false, timingLine = timingText())
            }.onFailure {
                zoomMillis = SystemClock.elapsedRealtime() - startedAt
                status = status.copy(
                    scaleLine = "放大失败：${it.message ?: "未知错误"}",
                    scaleIsError = true,
                    timingLine = timingText(),
                )
            }
        }
    }

    /** geoview-compose 的 onMapScaleChanged 回调：缓存比例尺并刷新状态行。 */
    fun onMapScaleChanged(scale: Double) {
        currentScale = scale
        status = status.copy(scaleLine = formatScale(scale), scaleIsError = false)
    }

    override fun onCleared() {
        super.onCleared()
        loadJob?.cancel()
        identifyJob?.cancel()
        zoomJob?.cancel()
        geodatabase?.let { runCatching { it.close() } }
        geodatabase = null
        loadedLayers = emptyList()
        arcGISMap.operationalLayers.clear()
    }

    private fun fileLine(file: File): Pair<String, Boolean> =
        if (file.isFile) {
            val megabytes = file.length() / (1024.0 * 1024.0)
            "已就位（%.1f MB）：%s".format(megabytes, file.absolutePath) to false
        } else {
            "未就位：${file.absolutePath}" to true
        }

    private fun pushHints(file: File): List<String> = listOf(
        "探针数据未就位，先在电脑上推送一次（包名是 debug 后缀）：",
        "adb push <本机路径>\\layers.geodatabase /data/local/tmp/layers.geodatabase",
        "adb shell \"run-as com.fshake.mapboard.debug mkdir -p files/spike\"",
        "adb shell \"run-as com.fshake.mapboard.debug cp /data/local/tmp/layers.geodatabase files/spike/layers.geodatabase\"",
        "目标路径：${file.absolutePath}",
    )

    private fun timingText(): String {
        val parts = buildList {
            loadMillis?.let { add("加载 ${formatMillis(it)}") }
            identifyMillis?.let { add("identify ${formatMillis(it)}") }
            zoomMillis?.let { add("缩放 ${formatMillis(it)}") }
        }
        return if (parts.isEmpty()) "—" else parts.joinToString(" / ")
    }

    private fun formatMillis(millis: Long): String =
        if (millis < 1000) "$millis ms" else "%.1f s".format(millis / 1000.0)

    private fun formatScale(scale: Double): String =
        if (scale >= 10) "1:${"%,.0f".format(scale)}" else "1:${"%.2f".format(scale)}"
}
