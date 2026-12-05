package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.repo.BasemapRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TileRepository
import com.fshake.mapboard.domain.repo.TileCacheStats

/** 改设置：立即写内存与磁盘（量小，不做批量）。 */
class UpdateSettingsUseCase(
    private val settingsRepository: SettingsRepository,
) {
    suspend fun run(transform: (MapSettings) -> MapSettings) {
        settingsRepository.update(transform)
    }
}

/** 清空瓦片缓存，返回清空后的统计。 */
class ClearTileCacheUseCase(
    private val basemapRepository: BasemapRepository,
) {
    suspend fun run(): TileCacheStats = basemapRepository.clearCache()
}
