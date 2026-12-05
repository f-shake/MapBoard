package com.fshake.mapboard.ui.basemap

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.BasemapSource
import com.fshake.mapboard.domain.model.CustomBasemap
import com.fshake.mapboard.domain.repo.BasemapRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TileCacheStats
import com.fshake.mapboard.domain.repo.TileRepository
import com.fshake.mapboard.domain.usecase.ClearTileCacheUseCase
import com.fshake.mapboard.ui.UiText
import com.fshake.mapboard.ui.formatBytes as sharedFormatBytes
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** 底图面板的展示状态。 */
data class BasemapUiState(
    val sources: List<BasemapSource> = emptyList(),
    val selectedId: String = "",
    val cache: TileCacheStats = TileCacheStats(0, 0),
    val tileCacheEnabled: Boolean = true,
    val addError: String? = null,
    val message: UiText? = null,
)

/**
 * 底图面板：切换、添加/删除自定义源、缓存统计与清空。
 *
 * 与设置页共用同一份 `MapSettings`（`SettingsRepository` 里的 StateFlow），
 * 所以这边的“缓存开关”就是设置页那一项，不需要两处同步。
 */
@HiltViewModel
class BasemapViewModel @Inject constructor(
    private val basemapRepository: BasemapRepository,
    private val settingsRepository: SettingsRepository,
    private val tileRepository: TileRepository,
) : ViewModel() {

    private val clearTileCache = ClearTileCacheUseCase(basemapRepository)

    private val _state = MutableStateFlow(BasemapUiState())
    val state: StateFlow<BasemapUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _state.update { current ->
                    current.copy(
                        sources = basemapRepository.catalog(settings),
                        selectedId = basemapRepository.resolve(settings).id,
                        tileCacheEnabled = settings.tileCacheEnabled,
                    )
                }
            }
        }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val settings = settingsRepository.settings.value
            val stats = runCatching { tileRepository.stats() }
                .onFailure { Timber.w(it, "读缓存统计失败") }
                .getOrDefault(TileCacheStats(0, 0))
            _state.update { current ->
                current.copy(
                    sources = basemapRepository.catalog(settings),
                    selectedId = basemapRepository.resolve(settings).id,
                    tileCacheEnabled = settings.tileCacheEnabled,
                    cache = stats,
                )
            }
        }
    }

    fun select(source: BasemapSource) {
        viewModelScope.launch {
            val error = basemapRepository.switchTo(
                BasemapRef(if (source.isBuiltin) BasemapKind.Builtin else BasemapKind.Custom, source.id),
            )
            _state.update { current ->
                current.copy(
                    selectedId = source.id,
                    message = error?.let { UiText.Literal(it.userMessage()) } ?: current.message,
                )
            }
        }
    }

    /**
     * 新增自定义源。
     *
     * 返回 true 表示保存成功，界面据此关掉对话框；失败时保持对话框打开并把原因显示在里面。
     * 校验必须在这里做（地址模板的规则在领域层），所以调用方要等返回值，不能先关对话框。
     */
    suspend fun add(name: String, urlTemplate: String): Boolean {
        val error = basemapRepository.validate(name, urlTemplate)
        if (error != null) {
            _state.update { it.copy(addError = error.userMessage()) }
            return false
        }
        val settings = settingsRepository.settings.value
        val id = basemapRepository.nextCustomId(settings)
        val custom = CustomBasemap(id, name.trim(), urlTemplate.trim())
        settingsRepository.update { it.copy(customBasemaps = it.customBasemaps + custom) }
        // 源已经存下来了（校验通过），但地址不一定通：底图起不来要把原因说出来，
        // 否则界面提示“已添加”、地图却是空白
        val switchError = basemapRepository.switchTo(BasemapRef(BasemapKind.Custom, id))
        _state.update {
            it.copy(
                addError = null,
                selectedId = id,
                message = if (switchError != null) {
                    UiText.Literal(switchError.userMessage())
                } else {
                    UiText.Res(R.string.basemap_added, listOf(custom.name))
                },
            )
        }
        return true
    }

    fun delete(id: String) {
        viewModelScope.launch {
            val name = settingsRepository.settings.value.customBasemaps.firstOrNull { it.id == id }?.name.orEmpty()
            val error = basemapRepository.removeCustom(id)
            _state.update {
                it.copy(
                    message = if (error != null) {
                        UiText.Literal(error.userMessage())
                    } else {
                        UiText.Res(R.string.basemap_removed, listOf(name))
                    },
                )
            }
        }
    }

    fun setTileCacheEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.update { it.copy(tileCacheEnabled = enabled) }
            basemapRepository.applyCurrent()?.let { error ->
                _state.update { it.copy(message = UiText.Literal(error.userMessage())) }
            }
        }
    }

    fun clearCache() {
        viewModelScope.launch {
            val result = runCatching { clearTileCache.run() }
            val cleared = result.getOrNull()
            if (cleared == null) {
                Timber.w(result.exceptionOrNull(), "清空瓦片缓存失败")
                _state.update {
                    it.copy(
                        message = UiText.Literal(
                            ProjectError.CacheClearFailed(result.exceptionOrNull()?.message.orEmpty()).userMessage(),
                        ),
                    )
                }
                return@launch
            }
            _state.update {
                it.copy(
                    cache = TileCacheStats(0, 0),
                    message = UiText.Res(
                        R.string.cache_cleared,
                        listOf(cleared.fileCount, formatBytes(cleared.totalBytes)),
                    ),
                )
            }
        }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearAddError() {
        _state.update { it.copy(addError = null) }
    }

    companion object {
        /**
         * 设置页仍在用这个入口（`SettingsScreen` 调 `BasemapViewModel.formatBytes`）。
         * 实现已挪到 `Formatters.kt`，让文件通道与设置页共用同一份口径；签名保持不变，
         * 省得设置页跟着改。
         */
        fun formatBytes(bytes: Long): String = sharedFormatBytes(bytes)
    }
}
