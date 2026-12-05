package com.fshake.mapboard.domain.tiles

import java.util.Locale

/** 比例尺的显示参数：条宽（dp）与文字。 */
data class ScaleBarSpec(val widthDp: Float, val label: String)

/**
 * 比例尺的两个文案：条上的距离与 `1:xxx`。
 *
 * 用 `unitsPerDip`（Esri 的 `onUnitsPerDipChanged` 给的就是“每 dp 多少地图单位”）算条长，
 * 因此不需要知道设备 dpi，也不需要假设 WebMercator 的基准比例尺。
 */
object ScaleText {

    /** 常见比例尺条的目标宽度（dp）；实际条宽会取“整”数值后略短一些。 */
    const val TARGET_WIDTH_DP: Float = 72f

    fun bar(unitsPerDip: Double, targetWidthDp: Float = TARGET_WIDTH_DP): ScaleBarSpec {
        if (!unitsPerDip.isFinite() || unitsPerDip <= 0 || targetWidthDp <= 0) {
            return ScaleBarSpec(0f, "")
        }
        val target = unitsPerDip * targetWidthDp
        val nice = niceNumber(target)
        if (nice <= 0) {
            return ScaleBarSpec(0f, "")
        }
        return ScaleBarSpec(
            widthDp = (nice / unitsPerDip).toFloat(),
            label = distance(nice),
        )
    }

    /** `1:50000`；比例尺很小时保留小数，避免显示成 `1:0`。 */
    fun ratio(scale: Double): String {
        if (!scale.isFinite() || scale <= 0) {
            return ""
        }
        return if (scale >= 10) {
            String.format(Locale.US, "1:%,.0f", scale)
        } else {
            String.format(Locale.US, "1:%.2f", scale)
        }
    }

    /** 米/千米；整数值不带小数。 */
    fun distance(meters: Double): String = when {
        !meters.isFinite() || meters <= 0 -> ""
        meters >= 1000 -> String.format(Locale.US, "%.0f km", meters / 1000)
        meters >= 1 -> String.format(Locale.US, "%.0f m", meters)
        else -> String.format(Locale.US, "%.1f m", meters)
    }

    /** 取不超过 [target] 的最大“1/2/5 × 10^n”。 */
    internal fun niceNumber(target: Double): Double {
        if (!target.isFinite() || target <= 0) {
            return 0.0
        }
        var exponent = Math.floor(Math.log10(target))
        val magnitude = Math.pow(10.0, exponent)
        val normalized = target / magnitude
        val step = when {
            normalized >= 5 -> 5.0
            normalized >= 2 -> 2.0
            else -> 1.0
        }
        var value = step * magnitude
        // 浮点误差可能让 4.9999999 落到 5 以上，回退一档
        if (value > target) {
            exponent -= 1
            value = step * Math.pow(10.0, exponent)
        }
        return value
    }
}
