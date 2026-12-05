package com.fshake.mapboard.domain.model

/**
 * 图层标识：就是 `layers.json` 的 `SourceName`（geodatabase 表名）。
 *
 * 用值类包一层，避免把“图层 id”与“显示名”“表名以外的键”混成一个 String。
 * 空串在解码阶段已经被判成坏图层，所以这里直接要求非空白——真出现说明上游有 bug。
 */
@JvmInline
value class LayerId(val value: String) {
    init {
        require(value.isNotBlank()) { "图层 id 不能为空" }
    }
}
