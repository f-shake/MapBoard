package com.fshake.mapboard.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fshake.mapboard.BuildInfo
import com.fshake.mapboard.R
import com.fshake.mapboard.data.location.GmsAvailability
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
    /** 数值输入框（记录参数）的校验错误；同一时刻只会开一个输入框。 */
    val numberError: UiText? = null,
    val message: UiText? = null,
    /**
     * 本机能不能用 Google Play 服务的定位。
     *
     * 关掉时设置页把“使用Google融合定位”置灰——能开却永远不生效比不显示更让人费解。
     */
    val googleFusedAvailable: Boolean = true,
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
    private val gmsAvailability: GmsAvailability,
) : ViewModel() {

    private val updateSettings = UpdateSettingsUseCase(settingsRepository)

    private val _state = MutableStateFlow(
        SettingsUiState(
            versionName = buildInfo.versionName,
            versionCode = buildInfo.versionCode,
            // 只读一次：开关的可用性在进程生命周期内不会变（装 GMS 要重启应用）
            googleFusedAvailable = gmsAvailability.isAvailable(),
        ),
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

    /** 地图左下角比例尺：只控制显示，缩放与视点逻辑不受影响。 */
    fun setShowScaleBar(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(showScaleBar = enabled) } }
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

    /**
     * 定位实现：打开后改用 Google Play 服务的融合定位。
     *
     * 只在“开始采集”时生效（见 `SwitchableLocationSource`），记录中改它不会把当前这条轨迹
     * 切成两段；界面上不额外提示，设置项与轨迹抽屉的说明已经写清。
     */
    fun setUseGoogleFusedLocation(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(useGoogleFusedLocation = enabled) } }
    }

    /** 速度显示单位：库与 GPX 里仍是 m/s，这里只决定界面怎么显示。 */
    fun setSpeedUnit(unit: SpeedUnit) {
        viewModelScope.launch { updateSettings.run { it.copy(speedUnit = unit) } }
    }

    /** 前台常亮：由宿主应用窗口标志，设置里只存开关。 */
    fun setKeepScreenOn(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(keepScreenOn = enabled) } }
    }

    /** 后台 1 分钟自动退出：记录中/FTP 开着时不会退出，判断在 `MainActivity` 里。 */
    fun setExitWhenBackgrounded(enabled: Boolean) {
        viewModelScope.launch { updateSettings.run { it.copy(exitWhenBackgrounded = enabled) } }
    }

    /** 最短记录距离（米）。返回 true 表示已保存，false 时错误留在 [SettingsUiState.numberError]。 */
    fun setMinRecordDistance(text: String): Boolean = setNumber(
        text = text,
        range = MapSettings.MIN_RECORD_DISTANCE_RANGE,
        invalidRes = R.string.settings_record_distance_invalid,
    ) { settings, value -> settings.copy(minRecordDistanceMeters = value) }

    /** 最短记录时间间隔（秒）。 */
    fun setMinRecordInterval(text: String): Boolean = setNumber(
        text = text,
        range = MapSettings.MIN_RECORD_INTERVAL_RANGE,
        invalidRes = R.string.settings_record_interval_invalid,
    ) { settings, value -> settings.copy(minRecordIntervalSeconds = value) }

    /** 通知更新间隔（秒）。 */
    fun setNotificationInterval(text: String): Boolean = setNumber(
        text = text,
        range = MapSettings.NOTIFICATION_INTERVAL_RANGE,
        invalidRes = R.string.settings_notification_interval_invalid,
    ) { settings, value -> settings.copy(notificationIntervalSeconds = value) }

    /**
     * 三个整型设置项的公共路径：解析 → 校验区间 → 落盘。
     *
     * 越界不夹而是**拒绝**：手输 999 想表达的是“很大”，悄悄改成 60 只会让人以为设置没生效。
     */
    private fun setNumber(
        text: String,
        range: IntRange,
        invalidRes: Int,
        transform: (MapSettings, Int) -> MapSettings,
    ): Boolean {
        val value = text.trim().toIntOrNull()
        if (value == null || value !in range) {
            _state.update { it.copy(numberError = UiText.Res(invalidRes, listOf(range.first, range.last))) }
            return false
        }
        _state.update { it.copy(numberError = null) }
        viewModelScope.launch { updateSettings.run { settings -> transform(settings, value) } }
        return true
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

    /** 数值输入框被关掉时清错误，避免下次打开还挂着上一条红字。 */
    fun clearNumberError() {
        _state.update { it.copy(numberError = null) }
    }
}
