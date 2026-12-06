package com.fshake.mapboard.domain.track

import com.fshake.mapboard.domain.model.TrackPoint
import java.util.Locale

/**
 * GPX 点级 `<extensions>` 的键名与格式。
 *
 * 为什么单独成文件：键名与小数位是“对外数据格式”，写进 [GpxFormat] 的字符串拼接里
 * 就再也改不动了；抽出来以后，写文件（GPX）与回读校验（`:contract` 的 `GpxParser`）
 * 能引用同一批常量，键名拼错会在单测里立刻暴露。
 *
 * 键名一律小写：原 MAUI 版写的是 `<Accuracy>`/`<VerticalAccuracy>`，但 GPX 社区常用的
 * 扩展（`gpxx`、`gpxdata`）都是小写，且本项目没有任何消费者依赖大写。
 */
object TrackGpxExtensions {

    const val ACCURACY = "accuracy"
    const val VERTICAL_ACCURACY = "verticalAccuracy"
    /** 水平速度（米/秒）。原来误写成 `vspeed`（那是垂直速度的意思），2026-12-06 改正。 */
    const val SPEED = "speed"
    const val PRESSURE = "pressure"
    const val PRESSURE_DELTA = "pressureDelta"

    const val ACCURACY_DECIMALS = 1
    const val PRESSURE_DECIMALS = 2
    const val DELTA_DECIMALS = 1

    /**
     * 一个点要写出的扩展项（键 → 已格式化的值），按固定顺序。
     *
     * 没有值的项直接不出现；四项都没有时调用方不写 `<extensions>` 段——空元素会让解析器
     * 与桌面端都把“没数据”读成一个存在的扩展字典。
     */
    fun entries(point: TrackPoint): List<Pair<String, String>> = buildList {
        point.accuracyMeters?.takeIf { it.isFinite() }?.let {
            add(ACCURACY to format(it.toDouble(), ACCURACY_DECIMALS))
        }
        point.verticalAccuracyMeters?.takeIf { it.isFinite() }?.let {
            add(VERTICAL_ACCURACY to format(it.toDouble(), ACCURACY_DECIMALS))
        }
        point.speedMps?.takeIf { it.isFinite() }?.let {
            add(SPEED to format(it, ACCURACY_DECIMALS))
        }
        point.pressureHpa?.let { add(PRESSURE to format(it, PRESSURE_DECIMALS)) }
        point.pressureDeltaMeters?.let { add(PRESSURE_DELTA to format(it, DELTA_DECIMALS)) }
    }

    /**
     * 固定 [Locale.ROOT] 的定点格式：GPX 的数字必须用点号小数，
     * 否则德语区域会写出 `1013,25` 这种任何解析器都不认的值。
     */
    private fun format(value: Double, decimals: Int): String =
        String.format(Locale.ROOT, "%.${decimals}f", value)
}
