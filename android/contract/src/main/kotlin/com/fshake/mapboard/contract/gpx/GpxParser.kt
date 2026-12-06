package com.fshake.mapboard.contract.gpx

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilder
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Attr
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.ErrorHandler
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException

/**
 * GPX 只读解析（`javax.xml` DOM）。
 *
 * 不用 XmlPullParser：那是 Android-only，纯 JVM 单测跑不起来。
 * 安全方面禁用 DOCTYPE 与外部实体（GPX 不需要 DOCTYPE，防 XXE）。
 *
 * 解析范围：根 `gpx`、`metadata` 的 name/desc/time/distance/duration、
 * 全部 `trk`（name/desc）、每条 track 内全部 `trkseg`、每个 `trkpt` 的 lat/lon/ele/time，
 * 以及 `trkpt` 的 `<extensions>` 原始 XML 片段。`wpt`/`rte` 忽略（与 .NET 一致）。
 */
object GpxParser {

    /**
     * 解析文件；读取文件本身失败时抛 [IOException]（调用方另行处理）。
     * XML 语法错误抛 [GpxParseException]（[GpxErrorCode.NOT_XML]）。
     */
    fun parse(file: File): GpxDocument {
        val bytes = file.readBytes()
        val hasBom = bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        val offset = if (hasBom) 3 else 0
        return parseStream(ByteArrayInputStream(bytes, offset, bytes.size - offset))
    }

    /** 解析文本（容忍开头的 U+FEFF BOM）。 */
    fun parse(text: String): GpxDocument {
        val body = if (text.startsWith('\uFEFF')) text.substring(1) else text
        return parseSource(InputSource(StringReader(body)))
    }

    /** 解析输入流；XML 声明里的编码会被尊重。 */
    fun parse(stream: InputStream): GpxDocument = parseStream(stream)

    private fun parseStream(stream: InputStream): GpxDocument = parseSource(InputSource(stream))

    private fun parseSource(source: InputSource): GpxDocument {
        val document: Document = try {
            newDocumentBuilder().parse(source)
        } catch (e: SAXException) {
            throw GpxParseException(GpxErrorCode.NOT_XML, "GPX 文件不是合法的 XML：${e.message}", e)
        } catch (e: IOException) {
            throw GpxParseException(GpxErrorCode.NOT_XML, "GPX 文件不是合法的 XML：${e.message}", e)
        }
        return GpxReader().read(document)
    }

    private fun newDocumentBuilder(): DocumentBuilder {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching { factory.isExpandEntityReferences = false }
        runCatching { factory.isXIncludeAware = false }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
        runCatching { factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "") }
        runCatching { factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "") }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> InputSource(StringReader("")) }
        builder.setErrorHandler(object : ErrorHandler {
            override fun warning(exception: SAXParseException) = Unit

            override fun error(exception: SAXParseException) {
                throw exception
            }

            override fun fatalError(exception: SAXParseException) {
                throw exception
            }
        })
        return builder
    }
}

/** 单次解析的上下文；一次解析新建一个实例。 */
private class GpxReader {

    private val warnings = mutableListOf<GpxWarning>()
    private var pointIndex = 0
    private var rootNamespaces: List<Pair<String, String>> = emptyList()

    fun read(document: Document): GpxDocument {
        val root = document.documentElement
            ?: throw GpxParseException(GpxErrorCode.NOT_XML, "GPX 文件没有根元素")
        val rootName = localName(root)
        if (rootName != "gpx") {
            throw GpxParseException(GpxErrorCode.ROOT_NOT_GPX, "GPX 文件根元素不是 gpx（实际为 $rootName）")
        }
        // extensions 片段会被单独保存、以后拼进新文档；前缀声明只可能出现在祖先上，
        // 所以先记下根元素的 xmlns，序列化顶层扩展元素时补回去。
        rootNamespaces = (0 until root.attributes.length)
            .map { root.attributes.item(it) as Attr }
            .filter { it.name == "xmlns" || it.name.startsWith("xmlns:") }
            .map { it.name to it.value }
        val version = root.getAttribute("version").takeIf { it.isNotBlank() }
        val creator = root.getAttribute("creator").takeIf { it.isNotBlank() }
        val metadata = childElements(root, "metadata").firstOrNull()?.let { readMetadata(it) }
        val tracks = childElements(root, "trk").map { track -> readTrack(track) }
        return GpxDocument(
            version = version,
            creator = creator,
            metadata = metadata,
            tracks = tracks,
            warnings = warnings.toList(),
        )
    }

    private fun readMetadata(meta: Element): GpxMetadata {
        val name = childText(meta, "name", "metadata/name")
        val description = childText(meta, "desc", "metadata/desc")
        val time = childText(meta, "time", "metadata/time")?.let { parseTime(it, "metadata/time") }
        val extensions = childElements(meta, "extensions").firstOrNull()
        val distanceRaw = childText(meta, "distance", "metadata/distance")
            ?: extensions?.let { childText(it, "distance", "metadata/extensions/distance") }
        val distance = distanceRaw?.let { parseNumber(it, "distance") }
        val durationRaw = childText(meta, "duration", "metadata/duration")
            ?: extensions?.let { childText(it, "duration", "metadata/extensions/duration") }
        val duration = durationRaw?.let { parseDuration(it, "metadata/duration") }
        return GpxMetadata(name, description, time, distance, duration)
    }

    private fun readTrack(track: Element): GpxTrack = GpxTrack(
        name = readTrackLabel(track, "name"),
        description = readTrackLabel(track, "desc"),
        segments = childElements(track, "trkseg").map { segment ->
            GpxSegment(childElements(segment, "trkpt").map { point -> readPoint(point) })
        },
    )

    /** trk 的 name/desc：属性与同名子元素都支持，子元素优先（.NET 后读子元素覆盖属性）。 */
    private fun readTrackLabel(track: Element, tag: String): String? {
        val attribute = track.getAttribute(tag).takeIf { it.isNotBlank() }
        return childText(track, tag, "trk/$tag") ?: attribute
    }

    private fun readPoint(point: Element): GpxPoint {
        pointIndex += 1
        val latRaw = point.getAttribute("lat")
        val lonRaw = point.getAttribute("lon")
        if (latRaw.isBlank() || lonRaw.isBlank()) {
            throw GpxParseException(
                GpxErrorCode.POINT_MISSING_COORDINATE,
                "GPX 轨迹点缺少 lat 或 lon 属性（第 $pointIndex 个点）",
            )
        }
        val latitude = parseNumber(latRaw, "lat")
        val longitude = parseNumber(lonRaw, "lon")

        var elevation: Double? = null
        var time: Instant? = null
        var extensionsXml: String? = null
        var elevationSeen = false
        var timeSeen = false
        var extensionsSeen = false

        for (child in childElements(point)) {
            when (localName(child)) {
                "ele" -> {
                    if (elevationSeen) {
                        warnings += GpxWarning.DuplicateChild("trkpt/ele")
                    } else {
                        val raw = child.textContent?.trim()
                        if (!raw.isNullOrEmpty()) {
                            // "NaN"/"Infinity" 能被 toDouble 接受，但带进统计会污染爬升与里程
                            // （NaN 一路传播，界面上显示成 NaN 米）。高程这种非关键字段按
                            // “丢弃 + 警告”处理，不因为一个点的高程把整份文件判死。
                            val parsed = runCatching { parseNumber(raw, "ele") }.getOrNull()
                            if (parsed != null && parsed.isFinite()) {
                                elevation = parsed
                            } else {
                                warnings += GpxWarning.InvalidValue("trkpt/ele", raw)
                            }
                        }
                    }
                    elevationSeen = true
                }
                "time" -> {
                    if (timeSeen) {
                        warnings += GpxWarning.DuplicateChild("trkpt/time")
                    } else {
                        val raw = child.textContent?.trim()
                        if (!raw.isNullOrEmpty()) {
                            time = parseTime(raw, "trkpt/time")
                        }
                    }
                    timeSeen = true
                }
                "extensions" -> {
                    if (extensionsSeen) {
                        warnings += GpxWarning.DuplicateChild("trkpt/extensions")
                    } else {
                        extensionsXml = serializeChildren(child)
                    }
                    extensionsSeen = true
                }
                else -> Unit
            }
        }

        return GpxPoint(
            latitude = latitude,
            longitude = longitude,
            elevation = elevation,
            time = time,
            extensionsXml = extensionsXml,
        )
    }

    // ---- 值解析 ----

    /**
     * 数字解析：先按不变文化，失败再把逗号换成小数点重试（D18 的宽容口径）；
     * 仍失败抛 [GpxErrorCode.INVALID_NUMBER]。
     */
    private fun parseNumber(raw: String, field: String): Double {
        val text = raw.trim()
        text.toDoubleOrNull()?.let { return it }
        text.replace(',', '.').toDoubleOrNull()?.let { return it }
        throw GpxParseException(GpxErrorCode.INVALID_NUMBER, "GPX 数值无法解析：$raw（$field）")
    }

    /** 时间解析失败不抛异常，记警告并把该值置 null（计划 §7.4）。 */
    private fun parseTime(raw: String, path: String): Instant? {
        val text = raw.trim()
        if (text.isEmpty()) {
            return null
        }
        val normalized = if (text.length > 10 && text[10] == ' ') text.replaceRange(10, 11, "T") else text
        runCatching { OffsetDateTime.parse(normalized).toInstant() }.getOrNull()?.let { return it }
        runCatching { Instant.parse(normalized) }.getOrNull()?.let { return it }
        runCatching { LocalDateTime.parse(normalized).toInstant(ZoneOffset.UTC) }.getOrNull()?.let { return it }
        warnings += GpxWarning.InvalidTime(path, raw)
        return null
    }

    /** 时长解析：先按 ISO-8601（`PT24M58.042S`），再按 .NET TimeSpan 的 `hh:mm:ss.fffffff`。 */
    private fun parseDuration(raw: String, path: String): Duration? {
        val text = raw.trim()
        runCatching { Duration.parse(text) }.getOrNull()?.let { return it }
        parseClockDuration(text)?.let { return it }
        warnings += GpxWarning.InvalidValue(path, raw)
        return null
    }

    private fun parseClockDuration(text: String): Duration? {
        var body = text
        var negative = false
        if (body.startsWith('-')) {
            negative = true
            body = body.substring(1)
        }
        val parts = body.split(':')
        if (parts.size != 3) {
            return null
        }
        val dayPart: Long
        val hourPart: Long
        val dayHour = parts[0]
        if (dayHour.contains('.')) {
            val split = dayHour.split('.')
            if (split.size != 2) {
                return null
            }
            dayPart = split[0].toLongOrNull() ?: return null
            hourPart = split[1].toLongOrNull() ?: return null
        } else {
            dayPart = 0
            hourPart = dayHour.toLongOrNull() ?: return null
        }
        val minutePart = parts[1].toLongOrNull() ?: return null
        val secondText = parts[2]
        val secondPart: Long
        val nanoPart: Long
        if (secondText.contains('.')) {
            val split = secondText.split('.')
            if (split.size != 2) {
                return null
            }
            secondPart = split[0].toLongOrNull() ?: return null
            val fraction = split[1]
            if (fraction.isEmpty() || fraction.any { it !in '0'..'9' }) {
                return null
            }
            val padded = fraction.padEnd(9, '0').substring(0, 9)
            nanoPart = padded.toLongOrNull() ?: return null
        } else {
            secondPart = secondText.toLongOrNull() ?: return null
            nanoPart = 0
        }
        val duration = Duration.ofDays(dayPart)
            .plusHours(hourPart)
            .plusMinutes(minutePart)
            .plusSeconds(secondPart)
            .plusNanos(nanoPart)
        return if (negative) duration.negated() else duration
    }

    // ---- DOM 辅助 ----

    private fun childElements(parent: Element, name: String): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element && localName(node) == name) {
                result += node
            }
        }
        return result
    }

    private fun childElements(parent: Element): List<Element> {
        val result = mutableListOf<Element>()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            if (node is Element) {
                result += node
            }
        }
        return result
    }

    private fun childText(parent: Element, name: String, path: String): String? {
        val matches = childElements(parent, name)
        if (matches.size > 1) {
            warnings += GpxWarning.DuplicateChild(path)
        }
        val text = matches.firstOrNull()?.textContent?.trim()
        return if (text.isNullOrEmpty()) null else text
    }

    /** 取本地名：namespaceAware=false 时 localName 为 null，靠去掉前缀兜底。 */
    private fun localName(node: Node): String {
        val local = node.localName
        if (local != null) {
            return local
        }
        val name = node.nodeName
        val colon = name.indexOf(':')
        return if (colon >= 0) name.substring(colon + 1) else name
    }

    /**
     * 把 `<extensions>` 的子节点序列化回字符串（不含外层 `<extensions>`）。
     *
     * 只保留元素与非空白文本，属性原样输出；空白缩进会被丢弃，语义不变。
     */
    private fun serializeChildren(parent: Element): String? {
        val builder = StringBuilder()
        val nodes = parent.childNodes
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            when (node.nodeType) {
                Node.ELEMENT_NODE -> appendElement(node as Element, builder, rootNamespaces)
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                    val text = node.nodeValue.orEmpty()
                    if (text.isNotBlank()) {
                        builder.append(escapeText(text))
                    }
                }
                else -> Unit
            }
        }
        return if (builder.length == 0) null else builder.toString()
    }

    private fun appendElement(
        element: Element,
        builder: StringBuilder,
        inheritedNamespaces: List<Pair<String, String>> = emptyList(),
    ) {
        builder.append('<').append(element.nodeName)
        val attributes = element.attributes
        val written = mutableSetOf<String>()
        for (i in 0 until attributes.length) {
            val attribute = attributes.item(i) as? Attr ?: continue
            written += attribute.name
            builder.append(' ').append(attribute.name).append("=\"")
                .append(escapeAttribute(attribute.value)).append('"')
        }
        for ((name, value) in inheritedNamespaces) {
            if (name !in written) {
                builder.append(' ').append(name).append("=\"")
                    .append(escapeAttribute(value)).append('"')
            }
        }
        builder.append('>')
        val children = element.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            when (node.nodeType) {
                Node.ELEMENT_NODE -> appendElement(node as Element, builder)
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> {
                    val text = node.nodeValue.orEmpty()
                    if (text.isNotEmpty()) {
                        builder.append(escapeText(text))
                    }
                }
                else -> Unit
            }
        }
        builder.append("</").append(element.nodeName).append('>')
    }

    private fun escapeText(value: String): String {
        val builder = StringBuilder(value.length)
        for (c in value) {
            when (c) {
                '&' -> builder.append("&amp;")
                '<' -> builder.append("&lt;")
                '>' -> builder.append("&gt;")
                else -> builder.append(c)
            }
        }
        return builder.toString()
    }

    private fun escapeAttribute(value: String): String = escapeText(value)
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
