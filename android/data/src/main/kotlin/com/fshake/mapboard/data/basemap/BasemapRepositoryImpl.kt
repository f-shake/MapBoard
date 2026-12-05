package com.fshake.mapboard.data.basemap

import com.fshake.mapboard.data.map.MapRuntime
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.BasemapKind
import com.fshake.mapboard.domain.model.BasemapRef
import com.fshake.mapboard.domain.model.BasemapSource
import com.fshake.mapboard.domain.model.MapSettings
import com.fshake.mapboard.domain.repo.BasemapRepository
import com.fshake.mapboard.domain.repo.SettingsRepository
import com.fshake.mapboard.domain.repo.TileCacheStats
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 底图仓储：目录、切换、删除自定义源、清缓存。
 *
 * 切换是“先写设置、再重建底图图层”两步：设置是唯一真源，
 * 重建失败也不会让设置与界面不一致（下次进入照样按设置加载）。
 */
@Singleton
class BasemapRepositoryImpl @Inject constructor(
    private val catalog: BasemapCatalog,
    private val cache: FileTileCache,
    private val layerFactory: XyzTiledLayerFactory,
    private val settingsRepository: SettingsRepository,
    private val runtime: MapRuntime,
) : BasemapRepository {

    override fun catalog(settings: MapSettings): List<BasemapSource> = catalog.catalog(settings)

    override fun resolve(settings: MapSettings): BasemapSource = catalog.resolve(settings)

    override fun validate(name: String, urlTemplate: String): ProjectError? =
        catalog.validate(name, urlTemplate)

    override fun nextCustomId(settings: MapSettings): String = catalog.nextCustomId(settings)

    override suspend fun switchTo(ref: BasemapRef): ProjectError? {
        settingsRepository.update { it.copy(selectedBasemap = ref) }
        return applyCurrent()
    }

    override suspend fun removeCustom(id: String): ProjectError? {
        settingsRepository.update { settings ->
            val selected = settings.selectedBasemap
            settings.copy(
                customBasemaps = settings.customBasemaps.filterNot { it.id == id },
                selectedBasemap = if (selected.kind == BasemapKind.Custom && selected.id == id) {
                    BasemapRef.DEFAULT
                } else {
                    selected
                },
            )
        }
        // 递归删目录：几百 MB、上万个文件，不能留在主线程
        withContext(Dispatchers.IO) { cache.deleteSource(id) }
        return applyCurrent()
    }

    override suspend fun clearCache(): TileCacheStats = withContext(Dispatchers.IO) { cache.clear() }

    /** 按当前设置重建底图图层（设置改过之后调用）。 */
    override suspend fun applyCurrent(): ProjectError? {
        val settings = settingsRepository.settings.value
        // 缓存上限的唯一消费点：设置改了之后下一次重建就生效
        cache.limitBytes = settings.tileCacheLimitMb.toLong() * BYTES_PER_MB
        val source = catalog.resolve(settings)
        val layer = try {
            layerFactory.create(source, settings.tileCacheEnabled)
        } catch (e: Exception) {
            // 手改坏的地址模板不该让 App 起不来：报一条给界面，底图留空
            Timber.w(e, "底图源无法使用：%s（%s）", source.name, source.urlTemplate)
            return ProjectError.BasemapFailed
        }
        // CustomTiledLayer 也要 load 过才会开始要瓦片；不 load 就是一层透明的空白
        val loaded = layer.load()
        if (loaded.isFailure) {
            Timber.w(loaded.exceptionOrNull(), "底图图层加载失败：%s", source.name)
            runtime.setBasemap(layer)
            return ProjectError.BasemapFailed
        }
        runtime.setBasemap(layer)
        return null
    }

    private companion object {
        const val BYTES_PER_MB = 1024L * 1024L
    }
}
