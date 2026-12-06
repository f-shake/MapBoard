package com.fshake.mapboard.data.track

import com.fshake.mapboard.domain.track.TrackGpxExtensions
import timber.log.Timber

/**
 * 点级 `<extensions>` 里我们自己写出去的那几项。
 *
 * 全部可空：外部 GPX 的 extensions 是自由格式，缺项常见；缺失就是“不知道”，不是 0。
 */
internal data class PointExtensions(
    val accuracyMeters: Float? = null,
    val verticalAccuracyMeters: Float? = null,
    val speedMps: Double? = null,
    val pressureHpa: Double? = null,
    val pressureDeltaMeters: Double? = null,
) {
    val isEmpty: Boolean
        get() = accuracyMeters == null &&
            verticalAccuracyMeters == null &&
            speedMps == null &&
            pressureHpa == null &&
            pressureDeltaMeters == null
}

/**
 * 从 `GpxPoint.extensionsXml` 里取回精度、速度与气压（A7.3 第 4 条）。
 *
 * 为什么要有：这些字段是我们自己导出时写进 `<extensions>` 的（`GpxFileWriter` 写、`GpxParser`
 * 原样带回 `extensionsXml`），但导入器此前一律写死 null，于是导入的轨迹在气泡里“没有速度、
 * 没有精度”，而着色却用位移补算速度——同一条线，卡片说没速度、颜色却在表示速度。
 *
 * 为什么用正则而不是再解析一遍 XML：`extensionsXml` 的形态是我们自己确定的扁平标签，
 * 取法只有“按标签名找值”这一种，正则足够且不引入第二套 XML 读法。取不到、空串、非数字
 * 都给 null——外部文件的 extensions 可能是任意结构，解析失败不该让整条轨迹导入失败。
 */
internal object GpxPointExtensions {

    /**
     * 五个标签的取值正则，**预先编译**。
     *
     * 为什么允许标签上带属性（`\b[^>]*>` 而不是只认 `\s*>`）：`GpxParser` 是
     * `isNamespaceAware = false`，会把根元素上的 `xmlns` 当普通属性收集，再在序列化
     * extensions 时**补写到每个顶层子元素**（`GpxParser.appendElement` 的 `inheritedNamespaces`）。
     * 于是标准 GPX（根上带 `xmlns`）解析出来的片段是
     * `<accuracy xmlns="http://www.topografix.com/GPX/1/1">8.6</accuracy>`，
     * 只认 `<accuracy>` 的写法一条都读不到；而本应用导出的 GPX 根上不写 xmlns，
     * 只看自己的文件永远发现不了。
     *
     * 为什么提成常量：导入是逐点循环（10 万点 = 50 万次调用），不该每次都编译一遍 Pattern。
     */
    private val NUMBER_PATTERNS: Map<String, Regex> = listOf(
        TrackGpxExtensions.ACCURACY,
        TrackGpxExtensions.VERTICAL_ACCURACY,
        TrackGpxExtensions.SPEED,
        TrackGpxExtensions.PRESSURE,
        TrackGpxExtensions.PRESSURE_DELTA,
    ).associateWith { name ->
        // 前缀可省（`<speed>`），也可带（`<gpxtpx:speed>`）；标签名后允许属性，再取文本
        Regex("<(?:[\\w.-]+:)?" + Regex.escape(name) + "\\b[^>]*>([^<]*)</")
    }

    fun parse(xml: String?): PointExtensions {
        if (xml.isNullOrBlank()) {
            return PointExtensions()
        }
        return try {
            PointExtensions(
                accuracyMeters = readNumber(xml, TrackGpxExtensions.ACCURACY)?.toFloat(),
                verticalAccuracyMeters = readNumber(xml, TrackGpxExtensions.VERTICAL_ACCURACY)?.toFloat(),
                speedMps = readNumber(xml, TrackGpxExtensions.SPEED),
                pressureHpa = readNumber(xml, TrackGpxExtensions.PRESSURE),
                pressureDeltaMeters = readNumber(xml, TrackGpxExtensions.PRESSURE_DELTA),
            )
        } catch (e: Exception) {
            // 只是附加信息，读不出来就当没有：不能因此让整条轨迹导不进来
            Timber.w(e, "解析 GPX 点级 extensions 失败，按无附加信息处理")
            PointExtensions()
        }
    }

    /**
     * 取某个标签的数值。
     *
     * 用 `[^<]*` 而不是 `[^<]+`：空标签（`<speed></speed>`）也算匹配，值按“非数字 → null”
     * 处理，免得空标签被当成“标签不存在”而与缺失混淆。
     */
    private fun readNumber(xml: String, name: String): Double? {
        val pattern = NUMBER_PATTERNS[name] ?: return null
        val raw = pattern.find(xml)?.groupValues?.get(1)?.trim().orEmpty()
        return raw.toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}
