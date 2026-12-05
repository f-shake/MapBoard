package com.fshake.mapboard.ui.attribute

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.domain.model.LayerId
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
) {
    val isEmpty: Boolean get() = page != null && page.total == 0L
}

/**
 * 属性表：只读、按页查询。
 *
 * 图层 id 与名字从路由参数来（类型安全路由），这里只负责翻页与重试。
 */
@HiltViewModel
class AttributeTableViewModel @Inject constructor(
    private val featureRepository: FeatureRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val route: AttributeTableRoute = savedStateHandle.toRoute()
    private val useCase = LoadAttributePageUseCase(featureRepository)

    private val _state = MutableStateFlow(
        AttributeTableUiState(layerId = route.layerId, title = route.layerName),
    )
    val state: StateFlow<AttributeTableUiState> = _state.asStateFlow()

    private val layerId = LayerId(route.layerId)

    init {
        load(0)
    }

    fun load(pageIndex: Int) {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            when (val result = useCase.run(layerId, pageIndex, _state.value.pageSize)) {
                is AttributePageResult.Loaded -> _state.update {
                    it.copy(page = result.page, loading = false)
                }

                is AttributePageResult.Failed -> _state.update {
                    it.copy(loading = false, error = result.error.userMessage())
                }
            }
        }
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
