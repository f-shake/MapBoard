package com.fshake.mapboard.data.map

import com.arcgismaps.geometry.Geometry
import com.arcgismaps.geometry.GeometryEngine
import com.arcgismaps.geometry.GeometryType
import com.arcgismaps.geometry.Multipart
import com.arcgismaps.geometry.MutablePart
import com.arcgismaps.geometry.MutablePartCollection
import com.arcgismaps.geometry.Point
import com.arcgismaps.geometry.Polygon
import com.arcgismaps.geometry.PolygonBuilder
import com.arcgismaps.geometry.Polyline
import com.arcgismaps.geometry.PolylineBuilder
import com.arcgismaps.mapping.layers.FeatureLayer
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditor
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditorElement
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditorGeometry
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditorMidVertex
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditorPart
import com.arcgismaps.mapping.view.geometryeditor.GeometryEditorVertex
import com.arcgismaps.mapping.view.geometryeditor.VertexTool
import com.fshake.mapboard.domain.error.EditError
import com.fshake.mapboard.domain.model.EditElement
import com.fshake.mapboard.domain.model.EditMode
import com.fshake.mapboard.domain.model.EditingState
import com.fshake.mapboard.domain.model.GeometryKind
import com.fshake.mapboard.domain.model.LayerEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 一次编辑会话：把 Esri 的 `GeometryEditor` 包成“领域状态 + 几个动作”。
 *
 * 为什么单独一类而不塞进 `MapRuntime`：会话有自己的生命周期（起、停、取消、重建恢复），
 * 而运行时负责的是“图层与地图”。拆开后 `MapRuntime` 不必知道编辑器里选中的是节点还是部分。
 *
 * 线程：所有方法都在主线程调用（与 `MapRuntime` 同一口径）。
 */
class GeometryEditSession(
    private val scope: CoroutineScope,
    private val snapSourceProvider: () -> List<FeatureLayer>,
) {

    private val _state = MutableStateFlow(EditingState())

    val state: StateFlow<EditingState> = _state.asStateFlow()

    private var editor: GeometryEditor? = null
    private var collector: Job? = null

    private var layer: FeatureLayer? = null
    private var entry: LayerEntry? = null
    private var feature: com.arcgismaps.data.Feature? = null

    /** 编辑已有要素时的 OID；地图重建（图层对象换新）后要用它重新查回来。 */
    private var objectId: Long? = null

    /** 起会话那一刻的几何 JSON：用来判断“有没有改动”（取消时要问一句）。 */
    private var initialJson: String? = null

    /** 最近一次几何快照：Activity 重建后用它把草稿塞回新编辑器。 */
    private var draftJson: String? = null

    /**
     * 上一次快照的 JSON。
     *
     * 必须跟它比，而不是“收到快照就当作几何变了”：选中节点、清选中这些操作也会让
     * `combine` 发出一次快照，几何本身没变。若在这里消费掉“新增部分”的标记，
     * 就会出现“按加号后最后一个点自己变成了新部分”——与桌面端/MAUI 的行为不一致。
     */
    private var lastSnapshotJson: String? = null

    /** 点了“新增部分”之后，下一次几何变化要把最后一段的末点拆成一个新部分。 */
    private var requestNewPart = false

    /** 这次会话是“新建”还是“改已有要素”。Activity 重建后靠它把编辑模式恢复回去。 */
    private var creating = false

    private var snappingEnabled: Boolean = true

    /** 当前会话里的要素（新建时是还没落库的草稿要素）。 */
    val editingFeature: com.arcgismaps.data.Feature? get() = feature

    /** 当前会话的目标图层。 */
    val targetLayer: FeatureLayer? get() = layer

    /** 会话目标图层的元数据（重建后按它的 id 找回新图层对象）。 */
    val targetEntry: LayerEntry? get() = entry

    /** 这次是新建还是编辑已有要素。 */
    val isCreating: Boolean get() = creating

    /** 编辑已有要素时的 OID；新建时为 null。 */
    val editingObjectId: Long? get() = objectId

    /**
     * 接上（或换掉）编辑器。
     *
     * Activity 重建时 Compose 会 `remember` 出一个新编辑器，旧的在视图销毁时已经释放；
     * 这里把草稿重新 `start` 进去，用户看到的是“旋转了一下，画的还在”，只是撤销栈没了。
     */
    fun attach(newEditor: GeometryEditor?, snappingEnabled: Boolean) {
        if (editor === newEditor) {
            return
        }
        // 换编辑器之前先把当前几何抓下来：Activity 重建时旧编辑器随视图销毁，
        // 这是草稿唯一的来源（不能只依赖 StateFlow 快照，它可能还没发出过）
        editor?.let { old ->
            runCatching { old.geometry.value?.toJson() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?.let { json ->
                    if (draftJson == null) {
                        draftJson = json
                        lastSnapshotJson = json
                    }
                }
        }
        collector?.cancel()
        editor = newEditor
        this.snappingEnabled = snappingEnabled
        if (newEditor == null) {
            // 有草稿就别清状态：Activity 重建时“新视图接上”与“旧视图释放”的先后不保证，
            // 清掉之后编辑条会消失、底栏恢复可点，而画到一半的草稿其实还在
            if (draftJson == null) {
                _state.value = EditingState()
            }
            return
        }
        collector = scope.launch { collect(newEditor) }
        restoreDraft(newEditor)
    }

    private fun restoreDraft(newEditor: GeometryEditor) {
        val json = draftJson ?: return
        val currentEntry = entry ?: return
        val geometry = runCatching { Geometry.fromJsonOrNull(json) }.getOrNull()
        if (geometry == null) {
            Timber.w("编辑草稿无法解析，放弃恢复：%s", json.take(80))
            return
        }
        configureTool(newEditor)
        runCatching { newEditor.start(geometry) }
            .onSuccess {
                // 光把几何塞回去不够：模式还是 NONE 的话，编辑条会消失、底栏恢复可点、
                // 返回键也不再取消编辑，而编辑器其实已经在吃手势
                publish(
                    _state.value.copy(
                        mode = if (creating) EditMode.CREATING else EditMode.EDITING,
                        layerId = currentEntry.id,
                        layerName = currentEntry.displayName,
                    ),
                )
                Timber.i("编辑草稿已恢复到新编辑器（%s）", if (creating) "新建" else "编辑")
            }
            .onFailure { Timber.w(it, "恢复编辑草稿失败") }
    }

    /** 重新起一次同样的会话（保存失败重试用）：几何来自刚才 `finish()` 的那一份。 */
    fun resumeAfterFailedSave(geometry: Geometry) {
        val target = editor ?: return
        configureTool(target)
        runCatching { target.start(geometry) }
            .onSuccess {
                draftJson = geometry.toJson()
                lastSnapshotJson = draftJson
                publish(
                    _state.value.copy(
                        mode = if (creating) EditMode.CREATING else EditMode.EDITING,
                        dirty = true,
                    ),
                )
            }
            .onFailure { Timber.w(it, "保存失败后恢复会话失败") }
    }

    /** 开始绘制新要素。[entry] 只用来填会话状态里的图层名与几何类型。 */
    fun startCreate(layer: FeatureLayer, entry: LayerEntry, snappingEnabled: Boolean): Boolean {
        if (_state.value.active) {
            Timber.i("拒绝重复开始绘制：已有会话在跑")
            return false
        }
        val target = editor ?: return false
        val table = layer.featureTable ?: return false
        val geometryType = table.geometryType ?: return false
        this.layer = layer
        this.entry = entry
        this.creating = true
        this.snappingEnabled = snappingEnabled
        this.feature = table.createFeature()
        this.initialJson = null
        this.draftJson = null
        this.lastSnapshotJson = null
        this.requestNewPart = false
        configureTool(target)
        target.start(geometryType)
        publish(_state.value.copy(mode = EditMode.CREATING))
        return true
    }

    /** 编辑已有要素的几何。 */
    fun startEdit(
        layer: FeatureLayer,
        feature: com.arcgismaps.data.Feature,
        entry: LayerEntry,
        snappingEnabled: Boolean,
        objectId: Long?,
    ): Boolean {
        if (_state.value.active) {
            Timber.i("拒绝重复开始编辑：已有会话在跑")
            return false
        }
        val target = editor ?: return false
        val geometry = feature.geometry ?: return false
        this.layer = layer
        this.entry = entry
        this.feature = feature
        this.objectId = objectId
        this.creating = false
        this.snappingEnabled = snappingEnabled
        this.initialJson = geometry.toJson()
        this.draftJson = initialJson
        this.lastSnapshotJson = initialJson
        this.requestNewPart = false
        configureTool(target)
        target.start(geometry)
        publish(_state.value.copy(mode = EditMode.EDITING))
        return true
    }

    /**
     * 保存前的几何校验。
     *
     * 校验在 `stop()` **之前**做：一旦停下编辑器，用户就没法接着把缺的点补上，
     * 只能重新画一遍。
     */
    fun validationError(): EditError? {
        val geometry = editor?.geometry?.value ?: return EditError.GeometryInvalid(1)
        return when (geometry) {
            is Point -> null
            is Polyline -> validateParts(geometry, minPoints = 2)
            is Polygon -> validateParts(geometry, minPoints = 3) ?: validateArea(geometry)
            is Multipart -> validateParts(geometry, minPoints = 2)
            else -> EditError.GeometryInvalid(1)
        }
    }

    /**
     * 面还要面积大于 0：环闭合后三个点也可能退化成一条线（A→B→A），
     * 只数点数会放它过去，直到写库才被 SDK 拒——那时会话已经结束，用户白画。
     */
    private fun validateArea(polygon: Polygon): EditError? =
        if (GeometryEngine.area(polygon) <= 0.0) EditError.GeometryInvalid(3) else null

    private fun validateParts(geometry: Multipart, minPoints: Int): EditError? {
        // 只要求“至少一段是完整的”：刚点了“新增部分”时最后一段往往只有一个点，
        // 用户在补第二个点之前顺手点了保存是常见操作。那一段会在 finish() 里被丢掉，
        // 不算整条图形不完整（否则会被拦下，用户还以为画错了）。
        val complete = geometry.parts.count { it.pointCount >= minPoints }
        if (complete == 0) {
            return EditError.GeometryInvalid(minPoints)
        }
        return null
    }

    /**
     * 结束编辑器并返回最终几何。
     *
     * **不清会话**：调用方写库成功后再调 [clearAfterSave]。写库可能失败，那时还要用
     * `layer`/`feature`/`mode` 把会话原样还回去（[resumeAfterFailedSave]）。
     */
    fun finish(): Geometry? {
        val target = editor ?: return null
        val geometry = runCatching { target.stop() }.getOrNull()
        return geometry?.let { sanitize(it) }
    }

    /** 保存成功后清掉会话。 */
    fun clearAfterSave() = clearSession()

    /**
     * 丢掉点数不够的段。
     *
     * 只可能出现在“新增部分之后还没点第二下”的情况：那一段留着会把一条合法折线变成
     * 含单点段的非法几何，写库时才会被 SDK 拒。保存时静默丢掉比让用户猜哪里不对好。
     */
    private fun sanitize(geometry: Geometry): Geometry = when (geometry) {
        is Polyline -> PolylineBuilder(geometry).let { builder ->
            if (dropShortParts(builder.parts, 2)) builder.toGeometry() else geometry
        }

        is Polygon -> PolygonBuilder(geometry).let { builder ->
            if (dropShortParts(builder.parts, 3)) builder.toGeometry() else geometry
        }

        else -> geometry
    }

    private fun dropShortParts(parts: MutablePartCollection, minPoints: Int): Boolean {
        val short = parts.filter { it.pointCount < minPoints }
        if (short.isEmpty()) {
            return false
        }
        short.forEach { parts.remove(it) }
        return true
    }

    /** 放弃会话：停下编辑器、清状态，不写库。 */
    fun cancel() {
        val target = editor
        runCatching { target?.stop() }
        clearSession()
    }

    fun undoDraft() {
        editor?.undo()
    }

    fun redoDraft() {
        editor?.redo()
    }

    fun deleteSelectedElement() {
        editor?.deleteSelectedElement()
    }

    /**
     * 新增一个部分。
     *
     * Esri 的 VertexTool 没有“用代码开一段新的”入口，所以沿用现版（MAUI）的做法：
     * 先清掉选中，等用户再点一个点时，把最后一段的末点拆成独立的一段（见 [splitLastVertex]）。
     * 这个做法不依赖 SDK 的部件手势，行为可预期。
     */
    fun addPart(): Boolean {
        val target = editor ?: return false
        if (_state.value.geometryKind == GeometryKind.POINT) {
            Timber.i("新增部分被拒：点图层没有部件概念")
            return false
        }
        if (!_state.value.active) {
            Timber.i("新增部分被拒：当前不在编辑状态")
            return false
        }
        Timber.i("新增部分：等下一次落点把末点拆成新段")
        requestNewPart = true
        target.clearSelection()
        return true
    }

    /**
     * 地图重建后把会话重新绑到新图层对象上。
     *
     * 地图重建会关掉旧 geodatabase，`layer`/`feature` 都成了废对象；不重绑的话下一次保存
     * 会拿已关闭的表写库。新建会话把旧草稿的属性抄到新要素上，编辑会话按 OID 重新查。
     */
    fun rebind(newLayer: FeatureLayer, newEntry: LayerEntry, newFeature: com.arcgismaps.data.Feature?) {
        val previous = feature
        this.layer = newLayer
        this.entry = newEntry
        this.feature = newFeature
        if (newFeature != null && previous != null) {
            // 新建会话：属性抽屉里改过的值不能因为一次旋转全丢。
            // 只抄可写字段：OID 由库分配，直接写会抛 “ObjectID is not an editable field”
            // （2026-12-06 实测：旋转时正是这条把应用带崩的）。
            val writable = newFeature.featureTable?.fields
                .orEmpty()
                .filter { EsriAttributeMapper.isWritableFieldType(it.fieldType) }
                .map { it.name }
                .toSet()
            previous.attributes.forEach { (name, value) ->
                if (name in writable) {
                    newFeature.attributes[name] = value
                }
            }
        }
        _state.value = _state.value.copy(
            layerId = newEntry.id,
            layerName = newEntry.displayName,
        )
        Timber.i("编辑会话已重绑到重建后的图层：%s", newEntry.displayName)
    }

    /** 起会话那一刻的几何 JSON；新建时为 null。撤销“改几何”要用它写回旧形状。 */
    fun initialGeometryJson(): String? = initialJson

    fun hasChanges(): Boolean = draftJson != initialJson

    private fun clearSession() {
        layer = null
        entry = null
        feature = null
        objectId = null
        creating = false
        initialJson = null
        draftJson = null
        lastSnapshotJson = null
        requestNewPart = false
        _state.value = EditingState()
    }

    private fun configureTool(target: GeometryEditor) {
        target.tool = VertexTool()
        val snap = target.snapSettings
        snap.isEnabled = snappingEnabled
        snap.isFeatureSnappingEnabled = true
        snap.isHapticFeedbackEnabled = true
        snap.syncSourceSettings()
        val sources = snapSourceProvider().toSet()
        snap.sourceSettings.forEach { source ->
            source.isEnabled = sources.any { it === source.source }
        }
    }

    private suspend fun collect(target: GeometryEditor) {
        combine(
            target.canUndo,
            target.canRedo,
            target.selectedElement,
            target.geometry,
        ) { canUndo, canRedo, selected, geometry ->
            Snapshot(canUndo, canRedo, selected, geometry)
        }.collect { snapshot ->
            onGeometrySnapshot(snapshot)
            publish(_state.value)
        }
    }

    private fun onGeometrySnapshot(snapshot: Snapshot) {
        val geometry = snapshot.geometry
        val json = geometry?.toJson()
        val geometryChanged = json != null && json != lastSnapshotJson
        if (json != null) {
            // 只有真有几何才覆盖：编辑器随旧视图销毁时 `geometry` 会变成 null，
            // 若把它写进草稿，旋转后就没东西可恢复了（2026-12-06 实测）
            lastSnapshotJson = json
            draftJson = json
        } else if (editor != null && draftJson != null) {
            // 编辑器还在、几何却是 null：这是用户把顶点全删光了（A5 遗留风险 R2）。
            // 此时不能保留旧草稿，否则旋转后会把已经撤销掉的那一笔又画回来。
            // 编辑器不在（attach(null)）的那条路走上面的分支，草稿原样保留。
            lastSnapshotJson = null
            draftJson = null
        }
        if (!geometryChanged) {
            return
        }
        if (requestNewPart && geometry is Multipart) {
            requestNewPart = false
            val split = runCatching { splitLastVertex(geometry) }
                .onFailure { Timber.w(it, "拆分新部分失败") }
                .getOrNull()
            if (split != null) {
                Timber.i("新部分：已拆分（部件数 %d）", (split as? Multipart)?.parts?.size ?: -1)
                editor?.replaceGeometry(split)
            } else {
                Timber.w("新部分：拆分未成功（几何类型或多段点数不满足）")
            }
        }
    }

    private fun publish(fallback: EditingState) {
        val target = editor ?: return
        val geometry = target.geometry.value
        val entry = entry
        _state.value = fallback.copy(
            layerId = entry?.id ?: fallback.layerId,
            layerName = entry?.displayName ?: fallback.layerName,
            geometryKind = kindOf(geometry) ?: fallback.geometryKind,
            canUndo = target.canUndo.value,
            canRedo = target.canRedo.value,
            selectedElement = elementOf(target.selectedElement.value),
            partCount = partCountOf(geometry),
            vertexCount = vertexCountOf(geometry),
            dirty = hasChanges(),
        )
    }

    private fun kindOf(geometry: Geometry?): GeometryKind? = when (geometry) {
        is Point -> GeometryKind.POINT
        is Polyline -> GeometryKind.LINE
        is Polygon -> GeometryKind.POLYGON
        else -> null
    }

    private fun partCountOf(geometry: Geometry?): Int = when (geometry) {
        is Multipart -> geometry.parts.size
        is Point -> 1
        else -> 0
    }

    private fun vertexCountOf(geometry: Geometry?): Int = when (geometry) {
        is Multipart -> geometry.parts.sumOf { it.pointCount }
        is Point -> 1
        else -> 0
    }

    private fun elementOf(element: GeometryEditorElement?): EditElement = when (element) {
        is GeometryEditorVertex -> EditElement.VERTEX
        is GeometryEditorMidVertex -> EditElement.MID_VERTEX
        is GeometryEditorPart -> EditElement.PART
        is GeometryEditorGeometry -> EditElement.GEOMETRY
        else -> EditElement.NONE
    }

    /**
     * 把最后一段的末点拆成一个新部分。
     *
     * 前置条件由调用方保证（用户刚点了一个新点，最后一段至少 2 个点）。
     */
    private fun splitLastVertex(geometry: Multipart): Geometry? = when (geometry) {
        is Polyline -> PolylineBuilder(geometry).let { builder ->
            if (!splitParts(builder.parts)) null else builder.toGeometry()
        }

        is Polygon -> PolygonBuilder(geometry).let { builder ->
            if (!splitParts(builder.parts)) null else builder.toGeometry()
        }

        else -> null
    }

    /**
     * 把最后一段的末点拆成独立一段。
     *
     * 前置条件由调用方保证（用户刚点了一个新点，最后一段至少 2 个点）；不满足返回 false，
     * 让调用方放弃这次拆分而不是硬造一个只有单点的部分。
     */
    private fun splitParts(parts: MutablePartCollection): Boolean {
        if (parts.isEmpty()) {
            return false
        }
        val last = parts.last()
        if (last.pointCount < 2) {
            return false
        }
        val points = last.points.toList()
        val reference = points.first().spatialReference
        val tail = points.last()
        val head = points.dropLast(1)
        parts.removeAt(parts.lastIndex)
        parts.add(MutablePart(reference).apply { head.forEach { addPoint(it) } })
        parts.add(MutablePart(reference).apply { addPoint(tail) })
        return true
    }

    private data class Snapshot(
        val canUndo: Boolean,
        val canRedo: Boolean,
        val selected: GeometryEditorElement?,
        val geometry: Geometry?,
    )
}
