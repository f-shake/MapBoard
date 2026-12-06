package com.fshake.mapboard.ui.attribute

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.query.FeatureQuery
import com.fshake.mapboard.domain.query.QueryWhereBuilder
import com.fshake.mapboard.domain.repo.AttributePageResult
import com.fshake.mapboard.domain.repo.FeatureRepository
import com.fshake.mapboard.domain.usecase.LoadAttributePageUseCase
import com.fshake.mapboard.navigation.AttributeTableRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 属性表页的展示状态。 */
data class AttributeTableUiState(
    val layerId: String = "",
    val title: String = "",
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
 * 图层 id 与名字从路由参数来（类型安全路由），这里只负责翻页与重试。
 */
@HiltViewModel
class AttributeTableViewModel @Inject constructor(
    private val featureRepository: FeatureRepository,
    private val exportRepository: com.fshake.mapboard.domain.repo.ExportRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val route: AttributeTableRoute = savedStateHandle.toRoute()
    private val useCase = LoadAttributePageUseCase(featureRepository)

    private val _state = MutableStateFlow(
        AttributeTableUiState(layerId = route.layerId, title = route.layerName),
    )
    val state: StateFlow<AttributeTableUiState> = _state.asStateFlow()

    private val layerId = LayerId(route.layerId)

    /** 当前生效的 where 子句；每次查询都由 `QueryWhereBuilder` 重新生成，不缓存旧字符串。 */
    private var whereClause: String? = null

    init {
        load(0)
    }

    fun load(pageIndex: Int) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val result = useCase.run(layerId, pageIndex, _state.value.pageSize, whereClause)) {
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
        viewModelScope.launch {
            val result = exportRepository.exportAttributeCsv(layerId, whereClause)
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
        viewModelScope.launch {
            val result = exportRepository.exportLayerGeoJson(layerId, whereClause)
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







