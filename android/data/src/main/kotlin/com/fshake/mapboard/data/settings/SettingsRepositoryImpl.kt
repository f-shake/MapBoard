package com.fshake.mapboard.data.settings

import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.repo.SettingsRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * 设置的内存副本 + 磁盘落盘。
 *
 * 内存里放 `StateFlow` 是为了让地图、面板、设置页看到同一份值；
 * 每次 `update` 都立即写盘（设置项少、改动频率低，不值得做批量）。
 */
@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val store: SettingsStore,
) : SettingsRepository {

    private val _settings = MutableStateFlow(MapSettings.DEFAULT)
    override val settings: StateFlow<MapSettings> = _settings.asStateFlow()

    override suspend fun load() = withContext(Dispatchers.IO) {
        _settings.value = store.read()
    }

    override suspend fun update(transform: (MapSettings) -> MapSettings) = withContext(Dispatchers.IO) {
        val next = transform(_settings.value)
        store.write(next)
        _settings.value = next
    }
}
