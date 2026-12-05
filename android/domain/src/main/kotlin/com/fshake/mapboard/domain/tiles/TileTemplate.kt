package com.fshake.mapboard.domain.tiles

/**
 * 校验通过后的瓦片 URL 模板。
 *
 * 桌面端与现版安卓的模板都用 `{x}/{y}/{z}` 命名，但 Esri 影像的真实模板是“行在前”的
 * `{z}/{y}/{x}`；切换瓦片时模板原样保留、只换值，所以两种写法都要支持。
 * 大小写不敏感（`{Z}` 也认），因为手填 URL 的人不该被大小写坑。
 */
@JvmInline
value class TileUrlTemplate private constructor(val raw: String) {

    /** [x] 是列号，[y] 是行号，[z] 是层级。 */
    fun url(z: Int, x: Int, y: Int): String = raw
        .replace(PLACEHOLDER_Z, z.toString())
        .replace(PLACEHOLDER_X, x.toString())
        .replace(PLACEHOLDER_Y, y.toString())

    companion object {
        private val PLACEHOLDER_X = Regex("\\{x\\}", RegexOption.IGNORE_CASE)
        private val PLACEHOLDER_Y = Regex("\\{y\\}", RegexOption.IGNORE_CASE)
        private val PLACEHOLDER_Z = Regex("\\{z\\}", RegexOption.IGNORE_CASE)

        /** 三个占位符缺一不可；空白模板直接判无效。 */
        fun parse(raw: String?): TileUrlTemplate? {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) {
                return null
            }
            if (!text.contains(PLACEHOLDER_X) || !text.contains(PLACEHOLDER_Y) || !text.contains(PLACEHOLDER_Z)) {
                return null
            }
            return TileUrlTemplate(text)
        }

        fun isValid(raw: String?): Boolean = parse(raw) != null
    }
}
