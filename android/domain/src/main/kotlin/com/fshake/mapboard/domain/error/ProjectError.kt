package com.fshake.mapboard.domain.error

/**
 * A2 会遇到的失败，以及给用户看的中文文案。
 *
 * 文案集中在这里而不是散在界面里：同一个失败（例如旧格式包）可能在导入、启动恢复
 * 两个路径出现，必须说同一句话。参数化的部分只带“是什么”，不带堆栈。
 */
sealed interface ProjectError {

    fun userMessage(): String

    // ---- 导入 ----

    data object NotZip : ProjectError {
        override fun userMessage() = "无法读取这个地图包：文件已损坏或不是 .mbmpkg"
    }

    data object NoLayersJson : ProjectError {
        override fun userMessage() = "地图包里没有 layers.json，不是有效的地图包"
    }

    data object NoGeodatabase : ProjectError {
        override fun userMessage() = "这是旧版地图包（没有 layers.geodatabase），请在桌面端重新导出后再导入"
    }

    data class UnsafeEntry(val entry: String) : ProjectError {
        override fun userMessage() = "地图包里含有不安全的路径（$entry），已拒绝导入"
    }

    data object NoSpace : ProjectError {
        override fun userMessage() = "存储空间不足，无法导入这个地图包"
    }

    data class LayersDecode(val detail: String) : ProjectError {
        override fun userMessage() = "layers.json 无法解析：$detail"
    }

    data class ReplaceFailed(val detail: String) : ProjectError {
        override fun userMessage() = "导入失败，已保留原来的工程：$detail"
    }

    /** 收件箱里的文件在点导入之前就没了（上传方撤回、被别处删掉）。 */
    data object InboxFileMissing : ProjectError {
        override fun userMessage() = "收件箱里已经没有这个文件，请刷新后重试"
    }

    // ---- 图层 ----

    data class TableMissing(val layer: String) : ProjectError {
        override fun userMessage() = "图层“$layer”在数据库里没有对应的表"
    }

    // ---- 底图与瓦片 ----

    data object BasemapFailed : ProjectError {
        override fun userMessage() = "底图加载失败：网络不可用或地址失效"
    }

    data class CustomBasemapInvalid(val reason: String) : ProjectError {
        override fun userMessage() = reason
    }

    // ---- 属性表 ----

    data class AttributeQueryFailed(val detail: String) : ProjectError {
        override fun userMessage() = "读取属性失败：$detail"
    }

    // ---- 缓存 ----

    data class CacheClearFailed(val detail: String) : ProjectError {
        override fun userMessage() = if (detail.isBlank()) {
            "清空缓存失败"
        } else {
            "清空缓存失败：$detail"
        }
    }
}
