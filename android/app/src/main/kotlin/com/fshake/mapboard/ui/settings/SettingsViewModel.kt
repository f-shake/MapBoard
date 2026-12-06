package com.fshake.mapboard.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fshake.mapboard.BuildInfo
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TileRepository
import com.fshake.mapboard.domain.usecase.UpdateSettingsUseCase
import com.fshake.mapboard.ui.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import timber.log.Timber

/** 设置页状态。 */
data class SettingsUiState(
    val settings: MapSettings = MapSettings.DEFAULT,
    val cacheFileCount: Long = 0,
    val cacheBytes: Long = 0,
    val versionName: String = "",
    val versionCode: Int = 0,
    val maxScaleError: UiText? = null,
    val message: UiText? = null,
)

/**
 * 设置最小集：旋转开关、瓦片缓存、最大比例尺、关于。
 *
 * 每一项改完立即落盘（设置项少，没有“保存”按钮）。
 */
@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val tileRepository: TileRepository,
    private val buildInfo: BuildInfo,
) : ViewModel() {

    private val updateSettings = UpdateSettingsUseCase(settingsRepository)

    private val _state = MutableStateFlow(
        SettingsUiState(versionName = buildInfo.versionName, versionCode = buildInfo.versionCode),
    )
    val state: StateFlow<SettingsUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _state.update { it.copy(settings = settings) }
            }
        }
        refreshCache()
    }

    fun setCanRotate(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(canRotate = enabled) } }
    }

    /** 顶点吸附：绘制/编辑时吸到可见图层的顶点与线；界面侧再同步给编辑仓储。 */
    fun setSnapping(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(snappingEnabled = enabled) } }
    }

    fun setTileCacheEnabled(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(tileCacheEnabled = enabled) } }
    }

    /** 采点来源策略：只影响“记录时收哪些来源”，与地图、底图无关。 */
    fun setOnlyHighAccuracySource(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(onlyHighAccuracySource = enabled) } }
    }

    /** 速度显示单位：库与 GPX 里仍是 m/s，这里只决定界面怎么显示。 */
    fun setSpeedUnit(unit: SpeedUnit) {
        viewModelScope.launch { updateSettings.run { it.copy(speedUnit = unit) } }
    }

    /** 返回 true 表示保存成功；失败时把错误留在状态里给输入框下方显示。 */
    fun setMaxScale(text: String): Boolean {
        val value = text.trim().toDoubleOrNull()
        if (value == null || value !in MapSettings.MAX_SCALE_RANGE) {
            _state.update { it.copy(maxScaleError = UiText.Res(R.string.settings_max_scale_invalid)) }
            return false
        }
        _state.update { it.copy(maxScaleError = null) }
        viewModelScope.launch { updateSettings.run { it.copy(maxScale = value) } }
        return true
    }

    fun clearCache() {
        viewModelScope.launch {
            val result = runCatching { tileRepository.clear() }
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
                    cacheFileCount = 0,
                    cacheBytes = 0,
                    message = UiText.Res(R.string.cache_cleared_simple, listOf(cleared.fileCount)),
                )
            }
        }
    }

    fun refreshCache() {
        viewModelScope.launch {
            val stats = runCatching { tileRepository.stats() }
                .onFailure { Timber.w(it, "读缓存统计失败") }
                .getOrNull() ?: return@launch
            _state.update { it.copy(cacheFileCount = stats.fileCount, cacheBytes = stats.totalBytes) }
        }
    }

    fun dismissMessage() {
        _state.update { it.copy(message = null) }
    }

    fun clearMaxScaleError() {
        _state.update { it.copy(maxScaleError = null) }
    }
}
