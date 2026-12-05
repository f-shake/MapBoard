package com.fshake.mapboard.data.basemap

import com.fshake.mapboard.domain.repo.TileCacheStats
import com.fshake.mapboard.domain.repo.TileRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 缓存统计与清空：界面只关心“多少文件、多大”。 */
@Singleton
class TileRepositoryImpl @Inject constructor(
    private val cache: FileTileCache,
) : TileRepository {

    override suspend fun stats(): TileCacheStats = withContext(Dispatchers.IO) { cache.stats() }

    override suspend fun clear(): TileCacheStats = withContext(Dispatchers.IO) { cache.clear() }
}
