package com.fshake.mapboard.contract

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * 契约层的 JSON 树解析配置。
 *
 * 只作为 [kotlinx.serialization.json.JsonElement] 解析器使用，不做 @Serializable 强映射：
 * layers.json 需要区分“缺键”和“显式 null”、需要逐条跳过非对象元素、需要拒绝 `1.0` 形式的
 * SelectedIndex，强映射表达不了这些语义。
 *
 * 宽容度对齐 Newtonsoft.Json（comments/trailing comma/无引号 token 都能读），
 * 但 [Json.coerceInputValues] 必须关闭：绝不把 null 静默补成默认值。
 */
@OptIn(ExperimentalSerializationApi::class)
val ContractJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    allowTrailingComma = true
    allowComments = true
    coerceInputValues = false
}
