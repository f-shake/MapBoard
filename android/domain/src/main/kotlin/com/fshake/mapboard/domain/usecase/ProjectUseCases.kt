package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.contract.layers.LayersJsonPatcher
import com.fshake.mapboard.domain.model.ImportProgress
import com.fshake.mapboard.domain.model.ImportSource
import com.fshake.mapboard.domain.repo.ImportResult
import com.fshake.mapboard.domain.repo.MapRepository
import com.fshake.mapboard.domain.repo.ProjectLoadResult
import com.fshake.mapboard.domain.repo.ProjectRepository

/**
 * 打开工程：读文件 → 合并偏好 → 建地图图层。
 *
 * 两步都成功才算 Loaded；建图层时个别图层失败不影响整体（可用性标在 [LayerEntry] 上）。
 */
class LoadProjectUseCase(
    private val projectRepository: ProjectRepository,
    private val mapRepository: MapRepository,
) {
    suspend fun run(): ProjectLoadResult {
        val loaded = projectRepository.loadProject()
        if (loaded !is ProjectLoadResult.Loaded) {
            return loaded
        }
        val entries = mapRepository.loadLayers(loaded.state)
        return ProjectLoadResult.Loaded(loaded.state.copy(layers = entries))
    }
}

/** 导入 `.mbmpkg` 并立刻切到新工程。 */
class ImportPackageUseCase(
    private val projectRepository: ProjectRepository,
    private val mapRepository: MapRepository,
) {
    suspend fun run(
        source: ImportSource,
        onProgress: (ImportProgress) -> Unit = {},
    ): ImportResult {
        // 先导入：仓储在内部已把新工程落盘、并回读出一份带图层表的状态。
        // 换表（clear + loadLayers）必须排在它后面——loadLayers 吃的就是这份回读结果，
        // 顺序反了会拿旧工程（哪怕只旧一份内存副本）重建图层栈，等于什么都没换。
        val imported = projectRepository.importPackage(source, onProgress)
        if (imported !is ImportResult.Success) {
            return imported
        }
        mapRepository.clear()
        val entries = mapRepository.loadLayers(imported.state)
        return ImportResult.Success(imported.state.copy(layers = entries))
    }
}

/**
 * 保存视点与当前选中。
 *
 * A6 起它们都写回 `layers.json`（图层配置的唯一来源），不再有单独的移动端偏好文件。
 */
class SaveViewpointUseCase(
    private val projectRepository: ProjectRepository,
    private val mapRepository: MapRepository,
) {
    suspend fun run(selectedIndex: Int): Boolean {
        val viewpoint = mapRepository.currentViewpoint() ?: return false
        return projectRepository.applyLayerPatches(
            listOf(
                LayersJsonPatcher.Patch.SetViewpoint(viewpoint),
                LayersJsonPatcher.Patch.SetSelectedIndex(selectedIndex),
            ),
        )
    }
}
