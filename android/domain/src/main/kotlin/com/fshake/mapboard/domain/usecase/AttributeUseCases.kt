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
    /**
     * [where] 是筛选子句（由 `QueryWhereBuilder` 生成），null 表示不筛。
     * 翻页与筛选必须走同一条路径：分两处查会让“共 N 条”和实际行数对不上。
     */
    suspend fun run(
        layerId: LayerId,
        pageIndex: Int,
        pageSize: Int = AttributePage.DEFAULT_PAGE_SIZE,
        where: String? = null,
    ): AttributePageResult {
        val safePage = pageIndex.coerceAtLeast(0)
        val safeSize = pageSize.coerceIn(1, 1000)
        return featureRepository.loadPage(layerId, safePage, safeSize, where)
    }
}
