package com.fshake.mapboard.contract.color

/**
 * 不依赖 Android 的颜色值对象。
 *
 * 内部按 0xAARRGGBB 存放，与 .NET `Color.ToArgb()` 同序；
 * 注意 layers.json 里 4 段字符串的顺序是 `A, R, G, B`（见 [DotNetColorParser]）。
 */
@JvmInline
value class MbColor(val argb: Int) {

    val alpha: Int get() = (argb ushr 24) and 0xFF

    val red: Int get() = (argb ushr 16) and 0xFF

    val green: Int get() = (argb ushr 8) and 0xFF

    val blue: Int get() = argb and 0xFF

    /** 八位大写十六进制（不带 #），用于日志与测试断言。 */
    fun toHexString(): String = "%08X".format(argb)

    override fun toString(): String = "MbColor(#${toHexString()})"

    companion object {
        /** `Color.Empty`：A=0 且 RGB=0,0,0。 */
        val EMPTY = MbColor(0x00000000)

        /** `Color.Transparent`：A=0 但 RGB=255,255,255。 */
        val TRANSPARENT = MbColor(0x00FFFFFF)

        val BLACK = MbColor(0xFF000000.toInt())
        val WHITE = MbColor(0xFFFFFFFF.toInt())
        val GREEN = MbColor(0xFF008000.toInt())
        val RED = MbColor(0xFFFF0000.toInt())
        val CORNSILK = MbColor(0xFFFFF8DC.toInt())
    }
}
