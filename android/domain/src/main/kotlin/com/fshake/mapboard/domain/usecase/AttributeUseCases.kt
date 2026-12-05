package com.fshake.mapboard.domain.usecase

import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.repo.AttributePageResult
import com.fshake.mapboard.domain.repo.FeatureRepository

/**
 * 读属性表的一页。
 *
 * 只取一页是刻意的：现版把整表拉进内存再翻页，32 字段的表一多就卡（B13 记录）。
 */
class LoadAttributePageUseCase(
    private val featureRepository: FeatureRepository,
) {
    suspend fun run(
        layerId: LayerId,
        pageIndex: Int,
        pageSize: Int = AttributePage.DEFAULT_PAGE_SIZE,
    ): AttributePageResult {
        val safePage = pageIndex.coerceAtLeast(0)
        val safeSize = pageSize.coerceIn(1, 1000)
        return featureRepository.loadPage(layerId, safePage, safeSize)
    }
}
