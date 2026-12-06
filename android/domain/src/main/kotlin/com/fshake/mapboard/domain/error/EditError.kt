package com.fshake.mapboard.domain.error

/**
 * 编辑相关的失败与给用户看的中文文案。
 *
 * 与 [ProjectError] 分开：编辑失败几乎都发生在“已经进到地图页之后”，提示的生命周期短
 * （Snackbar 或对话框），措辞也更像命令（“请先…”）而不是导入失败那种结果说明。
 */
sealed interface EditError {

    fun userMessage(): String

    /** 一个可编辑的图层都没有（全不可见、全关了编辑、或表只读）。 */
    data object NoEditableLayer : EditError {
        override fun userMessage() = "没有可编辑的可见图层"
    }

    /** 点名了某个图层，但它的 `layers.json` 里关掉了编辑，或表不可写。 */
    data class NotEditable(val layer: String) : EditError {
        override fun userMessage() = "图层“$layer”不可编辑"
    }

    /** 没选中要素就点了编辑/删除。 */
    data object NoSelection : EditError {
        override fun userMessage() = "请先选中一个要素"
    }

    /** 要素在点开之前已经被别处删掉了（或换包后不在了）。 */
    data object FeatureGone : EditError {
        override fun userMessage() = "要素已不存在，可能已被删除"
    }

    /** 图形点数不够：点必须非空、线至少 2 点、面至少 3 点。 */
    data class GeometryInvalid(val minPoints: Int) : EditError {
        override fun userMessage() = "图形不完整：至少需要 $minPoints 个点"
    }

    data class SaveFailed(val detail: String) : EditError {
        override fun userMessage() = if (detail.isBlank()) "保存失败" else "保存失败：$detail"
    }

    data class LoadFailed(val detail: String) : EditError {
        override fun userMessage() = if (detail.isBlank()) "读取属性失败" else "读取属性失败：$detail"
    }

    data class DeleteFailed(val detail: String) : EditError {
        override fun userMessage() = if (detail.isBlank()) "删除失败" else "删除失败：$detail"
    }

    data class UndoFailed(val detail: String) : EditError {
        override fun userMessage() = if (detail.isBlank()) "撤销失败" else "撤销失败：$detail"
    }

    data class RedoFailed(val detail: String) : EditError {
        override fun userMessage() = if (detail.isBlank()) "重做失败" else "重做失败：$detail"
    }

    /** 图层在数据库里没有对应的表（换包后配置与库对不上）。 */
    data class TableMissing(val layer: String) : EditError {
        override fun userMessage() = "图层“$layer”在数据库里没有对应的表"
    }

    /** 编辑器还没挂上（首帧之前、或地图视图正在重建）。 */
    data object EditorUnavailable : EditError {
        override fun userMessage() = "编辑器还没准备好，请稍后再试"
    }

    /**
     * 已经有一次编辑在进行，不能再起一次。
     *
     * 界面平时会禁用入口，但旋转、面板关闭、吸附并行点击都可能把第二次请求送到这里；
     * 直接再 `start` 会丢掉当前草稿，甚至让 SDK 抛异常。
     */
    data object AlreadyEditing : EditError {
        override fun userMessage() = "正在编辑，请先保存或取消"
    }

    /** 属性里有一行或多行不合法：带字段名，抽屉据此滚动到那一行。 */
    data class AttributeInvalid(val field: String, val detail: String) : EditError {
        override fun userMessage() = "属性“$field”无法保存：$detail"
    }
}
