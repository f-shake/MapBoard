package com.fshake.mapboard.data.features

import com.arcgismaps.LoadStatus
import com.arcgismaps.data.FieldType
import com.arcgismaps.data.QueryParameters
import com.fshake.mapboard.contract.layers.MapViewExtent
import com.fshake.mapboard.data.map.MapRuntime
import com.fshake.mapboard.domain.attribute.AttributeFieldResolver
import com.fshake.mapboard.domain.attribute.AttributeValueFormatter
import com.fshake.mapboard.domain.error.ProjectError
import com.fshake.mapboard.domain.model.AttributePage
import com.fshake.mapboard.domain.model.AttributeRow
import com.fshake.mapboard.domain.model.LayerId
import com.fshake.mapboard.domain.repo.AttributePageResult
import com.fshake.mapboard.domain.repo.FeatureRepository
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * 属性表的只读查询：一次只要一页，不把整表拉进内存。
 *
 * 现版是“全量查询 + 内存翻页”，32 字段的图层一多就卡（B13 的性能记录）。
 * 这里用 `resultOffset` + `maxFeatures` 让 Esri 只返回当前页。
 */
@Singleton
class FeatureRepositoryImpl @Inject constructor(
    private val runtime: MapRuntime,
) : FeatureRepository {

    override suspend fun loadPage(
        layerId: LayerId,
        pageIndex: Int,
        pageSize: Int,
        where: String?,
    ): AttributePageResult {
        val entry = runtime.entries()[layerId.value]
            ?: return AttributePageResult.Failed(ProjectError.TableMissing(layerId.value))
        val table = runtime.tableFor(layerId)
            ?: return AttributePageResult.Failed(ProjectError.TableMissing(entry.displayName))
        if (table.loadStatus.value != LoadStatus.Loaded) {
            val loaded = table.load()
            if (loaded.isFailure) {
                val message = loaded.exceptionOrNull()?.message ?: "表加载失败"
                return AttributePageResult.Failed(ProjectError.AttributeQueryFailed(message))
            }
        }

        val total = table.queryFeatureCount(
            QueryParameters().apply { if (where != null) whereClause = where },
        ).getOrElse { error ->
            return AttributePageResult.Failed(ProjectError.AttributeQueryFailed(error.message ?: "计数失败"))
        }
        val page = AttributePaging.clampPage(pageIndex, total, pageSize)
        val params = QueryParameters().apply {
            if (where != null) whereClause = where
            resultOffset = AttributePaging.offset(page, pageSize)
            maxFeatures = pageSize
            returnGeometry = false
        }
        val result = table.queryFeatures(params).getOrElse { error ->
            Timber.w(error, "属性表查询失败：%s", entry.displayName)
            return AttributePageResult.Failed(ProjectError.AttributeQueryFailed(error.message ?: "查询失败"))
        }

        val fields = AttributeFieldResolver.resolve(entry.info.fields, runtime.tableFields(layerId).orEmpty())
        val oidName = table.fields.firstOrNull { it.fieldType == FieldType.Oid }?.name
        val rows = result.iterator().asSequence().map { feature ->
            AttributeRow(
                objectId = oidName?.let { (feature.attributes[it] as? Number)?.toLong() } ?: 0L,
                values = fields.map { AttributeValueFormatter.format(feature.attributes[it.name]) },
            )
        }.toList()
        return AttributePageResult.Loaded(
            AttributePage(
                fields = fields,
                rows = rows,
                pageIndex = page,
                pageSize = pageSize,
                total = total,
            ),
        )
    }

    override suspend fun featureExtent(layerId: LayerId, objectId: Long): MapViewExtent? =
        runtime.featureExtent(layerId, objectId)
}

