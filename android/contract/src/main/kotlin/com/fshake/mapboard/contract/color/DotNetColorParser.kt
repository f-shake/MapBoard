package com.fshake.mapboard.contract.color

/**
 * 一次颜色解析的结果。
 *
 * [unknownName] 非 null 表示输入既不是十六进制、也不是数字分段、也不是命名色；
 * 此时按 .NET 的宽容行为返回 [MbColor.EMPTY]，由调用方决定是否记一条警告。
 */
data class ParsedColor(val color: MbColor, val unknownName: String? = null) {

    val isUnknown: Boolean get() = unknownName != null
}

/**
 * 复刻 .NET `System.Drawing.ColorConverter` 的字符串读入规则。
 *
 * 规则（与 contract-spec §2.1 一致）：
 * - 空串 → `0x00000000`（`Color.Empty`）
 * - `#` 开头：6 位 → `0xFF_RRGGBB`；8 位 → `AARRGGBB`
 * - 含逗号：3 段 → `0xFF_R_G_B`；4 段 → **`A_R_G_B`（不是 RGBA）**
 * - 否则按 142 项命名色表做大小写不敏感查找
 * - 首尾单引号先剥掉再查表（.NET 对未知名的写出形态是 `'X'`）
 * - 其余未知 → `0x00000000`
 *
 * 与 .NET 的差异：.NET 对“格式不对的字符串”会抛异常（整份 layers.json 判损坏），
 * 这里统一下沉为“未知色”由调用方决定（layers 解码器会记一条 UnknownColorName 警告）。
 */
object DotNetColorParser {

    /**
     * 解析一个颜色字符串。
     *
     * 带单引号但查表失败的输入不再算“未知色名”：那是 .NET 自己写出的未知色形态，
     * 读回结果就是透明黑，不应产生警告。
     */
    fun parse(raw: String): ParsedColor {
        val text = raw.trim()
        if (text.isEmpty()) {
            return ParsedColor(MbColor.EMPTY)
        }
        if (text.startsWith('#')) {
            val hex = parseHex(text)
            return if (hex != null) ParsedColor(hex) else ParsedColor(MbColor.EMPTY, raw)
        }
        if (text.contains(',')) {
            val parts = parseParts(text)
            return if (parts != null) ParsedColor(parts) else ParsedColor(MbColor.EMPTY, raw)
        }
        val quoted = text.length >= 2 && text.first() == '\'' && text.last() == '\''
        val name = if (quoted) text.substring(1, text.length - 1) else text
        val argb = NamedColors.argbOrNull(name)
        if (argb != null) {
            return ParsedColor(MbColor(argb))
        }
        return ParsedColor(MbColor.EMPTY, if (quoted) null else raw)
    }

    /** 解析 `#RRGGBB` 或 `#AARRGGBB`；格式不对返回 null。 */
    private fun parseHex(text: String): MbColor? {
        val hex = text.substring(1)
        if (hex.length != 6 && hex.length != 8) {
            return null
        }
        val value = hex.toLongOrNull(16) ?: return null
        val argb = if (hex.length == 6) (0xFF000000L or value).toInt() else value.toInt()
        return MbColor(argb)
    }

    /** 解析 `R, G, B` 或 `A, R, G, B`；任一段不是 0..255 的整数返回 null。 */
    private fun parseParts(text: String): MbColor? {
        val parts = text.split(',').map { it.trim() }
        if (parts.size != 3 && parts.size != 4) {
            return null
        }
        val channels = ArrayList<Int>(parts.size)
        for (part in parts) {
            val channel = part.toIntOrNull() ?: return null
            if (channel < 0 || channel > 255) {
                return null
            }
            channels.add(channel)
        }
        val alpha = if (channels.size == 4) channels[0] else 255
        val offset = channels.size - 3
        val red = channels[offset]
        val green = channels[offset + 1]
        val blue = channels[offset + 2]
        return MbColor((alpha shl 24) or (red shl 16) or (green shl 8) or blue)
    }
}
