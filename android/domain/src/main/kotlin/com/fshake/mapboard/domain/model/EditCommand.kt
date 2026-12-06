package com.fshake.mapboard.domain.model

import com.fshake.mapboard.domain.attribute.AttributeValue

/**
 * 一条已落库、可以撤销的编辑操作。
 *
 * 每条命令自带“逆操作需要的数据”，因为 Esri 本地库的写是即时提交的，撤销只能靠再写一次
 * 把旧值盖回去（见 A5 计划 §2.7）。几何用 JSON 字符串而不是领域几何类型：`:domain` 不认
 * Esri 几何，而 JSON 正好是 SDK 能直接吃回去的格式（`Geometry.toJson()`）。
 *
 * 不存“撤销后要用的 OID”这种运行期结果：删除被撤销时要素会以**新 OID**重建，
 * 由 [EditHistory.rewriteRedoTop] 负责把命令改过来。
 */
sealed interface EditCommand {

    val layerId: LayerId

    /** 新建要素：撤销 = 删掉它；重做 = 用同一份属性与几何再加一条。 */
    data class AddFeature(
        override val layerId: LayerId,
        val objectId: Long,
        val attributes: Map<String, AttributeValue>,
        val geometryJson: String,
    ) : EditCommand

    /** 几何提交：撤销 = 写回旧几何；重做 = 写回新几何。 */
    data class UpdateGeometry(
        override val layerId: LayerId,
        val objectId: Long,
        val beforeJson: String,
        val afterJson: String,
    ) : EditCommand

    /**
     * 属性提交：只记改过的字段，`null` 表示“这个字段原来是空/被清空”。
     *
     * 只记改过的字段是刻意的：32 个字段全量快照既大又容易把“本来就没动”的字段写回旧值。
     */
    data class UpdateAttributes(
        override val layerId: LayerId,
        val objectId: Long,
        val before: Map<String, AttributeValue?>,
        val after: Map<String, AttributeValue?>,
    ) : EditCommand

    /** 删除要素：撤销 = 用同一份属性与几何再加一条（新 OID），重做 = 删掉加回来的那条。 */
    data class DeleteFeature(
        override val layerId: LayerId,
        val objectId: Long,
        val attributes: Map<String, AttributeValue>,
        val geometryJson: String,
    ) : EditCommand
}

/**
 * 历史栈的对外快照。
 *
 * 只给界面“撤销/重做按钮亮不亮”与“还剩几步”用；命令本身不出 `:domain`。
 */
data class HistoryState(
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val undoCount: Int = 0,
    val redoCount: Int = 0,
) {
    companion object {
        val EMPTY: HistoryState = HistoryState()
    }
}
