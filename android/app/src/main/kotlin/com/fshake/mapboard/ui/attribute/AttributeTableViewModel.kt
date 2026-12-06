package com.fshake.mapboard.ui.attribute

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.query.FeatureQuery
import com.fshake.mapboard.domain.query.QueryWhereBuilder
import com.fshake.mapboard.domain.repo.AttributePageResult
import com.fshake.mapboard.domain.repo.ExportRepository
import com.fshake.mapboard.domain.repo.FeatureRepository
import com.fshake.mapboard.domain.usecase.LoadAttributePageUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 属性表抽屉的展示状态。 */
data class AttributeTableUiState(
    /** 表格对应的图层；空串表示还没打开过任何表。 */
    val layerId: String = "",
    val title: String = "",
    /** 抽屉是否打开。关掉之后状态（筛选、页码）仍然留着，再打开还是原来那份。 */
    val visible: Boolean = false,
    val page: AttributePage? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val pageSize: Int = AttributePage.DEFAULT_PAGE_SIZE,
    /** 生效中的筛选条件；空 = 全量。 */
    val query: FeatureQuery = FeatureQuery(),
    /** 筛选值非法时给界面的提示（抽屉内显示，不进页面级错误）。 */
    val queryError: String? = null,
    /** 导出成功/失败的提示；显示过一次就由界面清掉。 */
    val message: String? = null,
    /** 刚导出的文件路径：界面据此给“分享”入口（私有目录从文件管理器打不开）。 */
    val lastExportPath: String? = null,
) {
    val isEmpty: Boolean get() = page != null && page.total == 0L

    val filtering: Boolean get() = !query.isEmpty
}

/**
 * 属性表：只读、按页查询。
 *
 * 图层由地图页点名（[open]），不再从导航参数里读：属性表是地图页上的抽屉，
 * 关掉抽屉时状态必须留着——用户“定位”到某个要素之后还要能回来接着翻页
 * （A7 的 D12）。`hiltViewModel()` 在地图页的返回栈条目里取到它，所以整个 `MapScreen`
 * 生命周期内是同一个实例。
 */
@HiltViewModel
class AttributeTableViewModel @Inject constructor(
    private val featureRepository: FeatureRepository,
    private val exportRepository: ExportRepository,
) : ViewModel() {

    private val useCase = LoadAttributePageUseCase(featureRepository)

    private val _state = MutableStateFlow(AttributeTableUiState())
    val state: StateFlow<AttributeTableUiState> = _state.asStateFlow()

    /** 当前生效的 where 子句；每次查询都由 `QueryWhereBuilder` 重新生成，不缓存旧字符串。 */
    private var whereClause: String? = null

    /** 表格对应的图层；null = 还没打开过任何表（此时不许发查询）。 */
    private var layerId: LayerId? = null

    /**
     * 打开某个图层的属性表。
     *
     * 同一个图层再打开时**保留筛选与页码**（“回到刚刚那张表”就是这么实现的），
     * 包括“从来没筛过”的那种；换图层才重置成第一页全量。
     *
     * [query] 非空表示“打开并立刻按这个条件筛选”（查询要素走这条路）。条件与页数据
     * **只发一次请求**：先 open 再 applyQuery 会并发两次 load，先到的那次可能把筛选结果
     * 覆盖成全量，列表与地图上的高亮就对不上了。
     */
    fun open(layerId: String, layerName: String, query: FeatureQuery? = null) {
        val sameLayer = layerId == _state.value.layerId
        _state.update { it.copy(layerId = layerId, title = layerName, visible = true) }
        this.layerId = LayerId(layerId)
        if (!sameLayer) {
            whereClause = null
            _state.update { it.copy(query = FeatureQuery(), queryError = null, page = null) }
        }
        val keepPage = if (sameLayer) _state.value.page?.pageIndex ?: 0 else 0
        if (query == null) {
            load(keepPage)
            return
        }
        when (val built = QueryWhereBuilder.build(query)) {
            is QueryWhereBuilder.Result.Invalid -> {
                // 条件不合法：保留原来的筛选与页码，只把原因摆到抽屉里（抽屉这时已经打开，看得见）
                _state.update { it.copy(queryError = built.reason) }
                load(keepPage)
            }

            is QueryWhereBuilder.Result.Built -> {
                whereClause = built.clause
                _state.update { it.copy(query = query, queryError = null) }
                load(0)
            }
        }
    }

    /** 收起抽屉：不清状态，下次打开还是这份筛选与页码。 */
    fun close() {
        _state.update { it.copy(visible = false) }
    }

    fun load(pageIndex: Int) {
        val layer = layerId ?: return
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val result = useCase.run(layer, pageIndex, _state.value.pageSize, whereClause)) {
                is AttributePageResult.Loaded -> _state.update {
                    it.copy(page = result.page, loading = false)
                }

                is AttributePageResult.Failed -> _state.update {
                    it.copy(loading = false, error = result.error.userMessage())
                }
            }
        }
    }

    /**
     * 应用筛选：翻译成 where 子句后回到第一页。
     *
     * 条件非法时不改 `whereClause`，只把原因放进 [AttributeTableUiState.queryError] 让抽屉内提示，
     * 页面级错误留给真正的查询失败——两件事混在一起，用户会以为表坏了。
     */
    fun applyQuery(query: FeatureQuery) {
        when (val result = QueryWhereBuilder.build(query)) {
            is QueryWhereBuilder.Result.Invalid -> _state.update {
                it.copy(queryError = result.reason)
            }

            is QueryWhereBuilder.Result.Built -> {
                whereClause = result.clause
                _state.update { it.copy(query = query, queryError = null) }
                load(0)
            }
        }
    }

    /** 清掉筛选，回到全量。 */
    fun clearQuery() {
        whereClause = null
        _state.update { it.copy(query = FeatureQuery(), queryError = null) }
        load(0)
    }

    /** 导出当前图层的属性表；成功提示带上落盘文件名，失败给出原因。 */
    fun exportCsv() {
        val layer = layerId ?: return
        viewModelScope.launch {
            val result = exportRepository.exportAttributeCsv(layer, whereClause)
            _state.update {
                it.copy(
                    message = when (result) {
                        is com.fshake.mapboard.domain.repo.ExportResult.Exported ->
                            "已导出 " + result.rowCount + " 行到 " + java.io.File(result.path).name

                        is com.fshake.mapboard.domain.repo.ExportResult.Failed -> "导出失败：" + result.message
                    },
                    lastExportPath = (result as? com.fshake.mapboard.domain.repo.ExportResult.Exported)?.path,
                )
            }
        }
    }

    /** 导出当前图层为 GeoJSON。 */
    fun exportGeoJson() {
        val layer = layerId ?: return
        viewModelScope.launch {
            val result = exportRepository.exportLayerGeoJson(layer, whereClause)
            _state.update {
                it.copy(
                    message = when (result) {
                        is com.fshake.mapboard.domain.repo.ExportResult.Exported ->
                            "已导出 " + result.rowCount + " 个要素到 " + java.io.File(result.path).name

                        is com.fshake.mapboard.domain.repo.ExportResult.Failed -> "导出失败：" + result.message
                    },
                    lastExportPath = (result as? com.fshake.mapboard.domain.repo.ExportResult.Exported)?.path,
                )
            }
        }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun dismissQueryError() {
        _state.update { it.copy(queryError = null) }
    }

    fun nextPage() {
        val page = _state.value.page ?: return
        if (page.hasNext) {
            load(page.pageIndex + 1)
        }
    }

    fun previousPage() {
        val page = _state.value.page ?: return
        if (page.hasPrevious) {
            load(page.pageIndex - 1)
        }
    }

    fun setPageSize(size: Int) {
        _state.update { it.copy(pageSize = size) }
        load(0)
    }

    fun retry() {
        load(_state.value.page?.pageIndex ?: 0)
    }
}
