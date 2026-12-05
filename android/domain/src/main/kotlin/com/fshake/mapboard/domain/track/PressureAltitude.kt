package com.fshake.mapboard.domain.track

import kotlin.math.pow

/**
 * 气压 → 相对高差（国际标准大气）。
 *
 * 公式 `h = 44330 * (1 - (p / p0) ^ (1 / 5.255))` 是气压高度计的通用近似：把 p0 当作
 * “本段起点”后，`h` 就是相对起点的高差。刻意不做海平面校准——用户要的是“相对第一个点
 * 升了多少”，绝对海拔由 GPS 给，两者互不覆盖。
 *
 * 为什么不夹取越界值而是返回 null：300–1100 hPa 之外的读数只可能来自坏传感器或注册错
 * 单位（Pa 当 hPa 用），把它算成一个“8848 米”的假高差，比不显示更糟。
 */
object PressureAltitude {

    /** 标准大气压（hPa），只用于说明与诊断文案，不参与相对高差计算。 */
    const val STANDARD_PRESSURE_HPA: Double = 1013.25

    /** 合法的气压读数区间（hPa）：珠峰顶约 337，强低压中心约 870，1100 已是上限。 */
    val VALID_RANGE_HPA: ClosedFloatingPointRange<Double> = 300.0..1100.0

    /** 标准大气公式的指数。 */
    private const val EXPONENT = 1 / 5.255

    /**
     * 相对 [baseHpa] 的高差（米）：气压下降为正（上升），同压为 0。
     *
     * 任一参数越界或非有限值返回 null；[baseHpa] 为 0 或负数也返回 null（除零会得到 NaN）。
     */
    fun deltaMeters(pressureHpa: Double, baseHpa: Double): Double? {
        if (!isValid(pressureHpa) || !isValid(baseHpa)) {
            return null
        }
        val ratio = pressureHpa / baseHpa
        if (!ratio.isFinite() || ratio <= 0.0) {
            return null
        }
        val meters = 44330.0 * (1.0 - ratio.pow(EXPONENT))
        return if (meters.isFinite()) meters else null
    }

    /** 读数是否落在可信区间内。 */
    fun isValid(pressureHpa: Double): Boolean =
        pressureHpa.isFinite() && pressureHpa in VALID_RANGE_HPA
}
