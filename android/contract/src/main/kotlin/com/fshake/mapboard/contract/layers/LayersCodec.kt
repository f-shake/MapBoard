package com.fshake.mapboard.contract.layers

import com.fshake.mapboard.contract.ContractJson
import com.fshake.mapboard.contract.color.DotNetColorParser
import com.fshake.mapboard.contract.color.MbColor
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull

/**
 * layers.json 的只读解码器。
 *
 * 不用 @Serializable 强映射（见计划 §2.5），逐键读取以保留这些硬语义：
 * - `Layers` 缺键 = 空列表；显式 null = 整份损坏
 * - 数组元素非对象逐条跳过并记警告，不失败
 * - `SelectedIndex` 必须是整数 token（`1.0`/`"1"`/`[1]` 都判损坏）
 * - `MapViewExtentJson` 类型不对静默当 null（记警告）
 * - `Display`/`Interaction`/`Renderer` 显式 null 用默认值 + 警告（.NET 是延迟 NRE）
 * - 颜色是 .NET ColorConverter 文法（见 [DotNetColorParser]）
 *
 * A1 只读不写；A2/A4 也不写 layers.json。
 */
object LayersCodec {

    private const val UTF8_BOM_0 = 0xEF.toByte()
    private const val UTF8_BOM_1 = 0xBB.toByte()
    private const val UTF8_BOM_2 = 0xBF.toByte()

    /** 解码文本；[path] 只用于错误文案。 */
    fun decode(text: String, path: String = ""): LayersDecodeResult {
        val body = if (text.startsWith('\uFEFF')) text.substring(1) else text
        val root: JsonElement = try {
            ContractJson.parseToJsonElement(body)
        } catch (e: Exception) {
            return LayersDecodeResult.Failure(
                LayersDecodeException(
                    code = LayersErrorCode.NOT_JSON,
                    message = "JSON 解析失败：${e.message}",
                    path = path,
                    detail = e.message ?: e::class.java.name,
                    cause = e,
                ),
            )
        }
        if (root !is JsonObject) {
            return LayersDecodeResult.Failure(
                LayersDecodeException(
                    code = LayersErrorCode.NOT_JSON,
                    message = "根节点不是 JSON 对象（实际为 ${jsonTypeName(root)}）",
                    path = path,
                    detail = "根节点不是 JSON 对象（实际为 ${jsonTypeName(root)}）",
                ),
            )
        }
        return try {
            LayersDecodeResult.Success(ProjectDecoder(path).decode(root))
        } catch (e: LayersDecodeException) {
            LayersDecodeResult.Failure(e)
        }
    }

    /** 解码字节数组，容忍 UTF-8 BOM。 */
    fun decode(bytes: ByteArray, path: String = ""): LayersDecodeResult {
        val hasBom = bytes.size >= 3 &&
            bytes[0] == UTF8_BOM_0 && bytes[1] == UTF8_BOM_1 && bytes[2] == UTF8_BOM_2
        val offset = if (hasBom) 3 else 0
        return decode(String(bytes, offset, bytes.size - offset, Charsets.UTF_8), path)
    }

    /** 解码文件；读失败返回 [LayersErrorCode.UNREADABLE]。 */
    fun decode(file: File): LayersDecodeResult {
        val bytes = try {
            file.readBytes()
        } catch (e: Exception) {
            return LayersDecodeResult.Failure(
                LayersDecodeException(
                    code = LayersErrorCode.UNREADABLE,
                    message = "读取失败：${e.message}",
                    path = file.path,
                    detail = e.message ?: e::class.java.name,
                    cause = e,
                ),
            )
        }
        return decode(bytes, file.path)
    }

    /** 解码文本，失败时抛出 [LayersDecodeException]。 */
    @Throws(LayersDecodeException::class)
    fun decodeOrThrow(text: String, path: String = ""): LayersProject = when (val result = decode(text, path)) {
        is LayersDecodeResult.Success -> result.project
        is LayersDecodeResult.Failure -> throw result.error
    }
}

/** 一次解码的上下文：累积警告，抛致命错误。 */
private class ProjectDecoder(private val path: String) {

    private val warnings = mutableListOf<LayersWarning>()

    fun decode(root: JsonObject): LayersProject {
        val extentJson = readExtentJson(root)
        val extent = readExtent(extentJson)
        val selectedIndex = readSelectedIndex(root)
        val layers = readLayers(root)
        return LayersProject(
            mapViewExtent = extent,
            selectedIndex = selectedIndex,
            layers = layers,
            warnings = warnings.toList(),
            mapViewExtentJson = extentJson,
        )
    }

    private fun fail(
        code: LayersErrorCode,
        message: String,
        index: Int = -1,
        field: String = "",
        actualType: String = "",
        detail: String = "",
        cause: Throwable? = null,
    ): Nothing = throw LayersDecodeException(
        code = code,
        message = message,
        path = path,
        index = index,
        field = field,
        actualType = actualType,
        detail = detail,
        cause = cause,
    )

    private fun failField(index: Int, field: String, element: JsonElement?, detail: String = ""): Nothing {
        val type = jsonTypeName(element)
        return fail(
            code = LayersErrorCode.LAYER_FIELD_TYPE,
            message = "$field 类型不正确（实际为 $type）",
            index = index,
            field = field,
            actualType = type,
            detail = if (detail.isEmpty()) "$field 类型不正确（实际为 $type）" else detail,
        )
    }

    // ---- 顶层三个键 ----

    private fun readExtentJson(root: JsonObject): String? {
        val element = root["MapViewExtentJson"]
        if (element == null) {
            warnings += LayersWarning.InvalidMapViewExtent("缺少 MapViewExtentJson")
            return null
        }
        if (element is JsonNull) {
            warnings += LayersWarning.InvalidMapViewExtent("MapViewExtentJson 为 null")
            return null
        }
        if (element !is JsonPrimitive) {
            warnings += LayersWarning.InvalidMapViewExtent("MapViewExtentJson 是 ${jsonTypeName(element)} 而不是字符串")
            return null
        }
        if (!element.isString) {
            warnings += LayersWarning.InvalidMapViewExtent("MapViewExtentJson 是 ${jsonTypeName(element)} 而不是字符串")
            return null
        }
        return element.content
    }

    private fun readExtent(json: String?): MapViewExtent? {
        if (json == null) {
            return null
        }
        return when (val result = MapViewExtent.parseExtentJson(json)) {
            is MapViewExtentParseResult.Valid -> result.extent
            is MapViewExtentParseResult.Invalid -> {
                warnings += LayersWarning.InvalidMapViewExtent(result.detail)
                null
            }
        }
    }

    private fun readSelectedIndex(root: JsonObject): Int {
        val element = root["SelectedIndex"] ?: return 0
        if (element is JsonNull) {
            return 0
        }
        if (element !is JsonPrimitive) {
            failNotInteger(element)
        }
        if (element.isString) {
            failNotInteger(element)
        }
        val content = element.content
        if (!isIntegerToken(content)) {
            failNotInteger(element)
        }
        val value = content.toLongOrNull()
            ?: fail(
                code = LayersErrorCode.SELECTED_INDEX_OUT_OF_RANGE,
                message = "SelectedIndex 超出 Int 范围：$content",
                detail = content,
            )
        if (value < Int.MIN_VALUE || value > Int.MAX_VALUE) {
            fail(
                code = LayersErrorCode.SELECTED_INDEX_OUT_OF_RANGE,
                message = "SelectedIndex 超出 Int 范围：$content",
                detail = content,
            )
        }
        return value.toInt()
    }

    private fun failNotInteger(element: JsonElement): Nothing = fail(
        code = LayersErrorCode.SELECTED_INDEX_NOT_INTEGER,
        message = "SelectedIndex 不是整数 token（实际为 ${jsonTypeName(element)}）",
        actualType = jsonTypeName(element),
        detail = "SelectedIndex 不是整数 token",
    )

    private fun isIntegerToken(content: String): Boolean {
        if (content.isEmpty()) {
            return false
        }
        var start = 0
        if (content[0] == '-') {
            if (content.length == 1) {
                return false
            }
            start = 1
        }
        for (i in start until content.length) {
            if (content[i] !in '0'..'9') {
                return false
            }
        }
        return true
    }

    private fun readLayers(root: JsonObject): List<LayerInfo> {
        val element = root["Layers"] ?: return emptyList()
        if (element is JsonNull) {
            fail(
                code = LayersErrorCode.LAYERS_IS_NULL,
                message = "Layers 字段为 null",
                detail = "Layers 字段为 null，配置已损坏",
            )
        }
        if (element !is JsonArray) {
            fail(
                code = LayersErrorCode.LAYERS_NOT_ARRAY,
                message = "Layers 字段不是数组（实际为 ${jsonTypeName(element)}）",
                actualType = jsonTypeName(element),
                detail = "Layers 字段不是数组（实际为 ${jsonTypeName(element)}）",
            )
        }
        val layers = ArrayList<LayerInfo>(element.size)
        element.forEachIndexed { elementIndex, item ->
            if (item !is JsonObject) {
                warnings += LayersWarning.NonObjectLayerSkipped(elementIndex)
                return@forEachIndexed
            }
            layers += decodeLayer(elementIndex, item)
        }
        return layers
    }

    // ---- 图层 ----

    private fun decodeLayer(index: Int, o: JsonObject): LayerInfo {
        val name = stringField(o, "Name", null, index, "Name")
        val definitionExpression = stringField(o, "DefinitionExpression", "", index, "DefinitionExpression") ?: ""
        val group = stringField(o, "Group", null, index, "Group")
        val sourceName = stringField(o, "SourceName", null, index, "SourceName")
        if (sourceName == null) {
            warnings += LayersWarning.MissingSourceName(index, name)
        }

        val display = when (val element = o["Display"]) {
            null -> LayerDisplay()
            is JsonNull -> {
                warnings += LayersWarning.DefaultedObject(index, "Display")
                LayerDisplay()
            }
            is JsonObject -> decodeDisplay(index, element)
            else -> failField(index, "Display", element)
        }

        val interaction = when (val element = o["Interaction"]) {
            null -> LayerInteraction()
            is JsonNull -> {
                warnings += LayersWarning.DefaultedObject(index, "Interaction")
                LayerInteraction()
            }
            is JsonObject -> decodeInteraction(index, element)
            else -> failField(index, "Interaction", element)
        }

        val renderer = when (val element = o["Renderer"]) {
            null -> UniqueValueRendererInfo()
            is JsonNull -> {
                warnings += LayersWarning.DefaultedObject(index, "Renderer")
                UniqueValueRendererInfo()
            }
            is JsonObject -> decodeRenderer(index, element)
            else -> failField(index, "Renderer", element)
        }

        val fields = decodeFields(index, o["Fields"])
        val labels = decodeLabels(index, o["Labels"])
        val layerVisible = booleanField(o, "LayerVisible", true, index, "LayerVisible")

        return LayerInfo(
            definitionExpression = definitionExpression,
            display = display,
            fields = fields,
            group = group,
            interaction = interaction,
            labels = labels,
            layerVisible = layerVisible,
            name = name,
            renderer = renderer,
            sourceName = sourceName,
        )
    }

    private fun decodeDisplay(index: Int, o: JsonObject): LayerDisplay = LayerDisplay(
        maxScale = doubleField(o, "MaxScale", 0.0, index, "Display.MaxScale"),
        minScale = doubleField(o, "MinScale", 0.0, index, "Display.MinScale"),
        opacity = doubleField(o, "Opacity", 1.0, index, "Display.Opacity"),
        renderingMode = intField(o, "RenderingMode", 0, index, "Display.RenderingMode"),
    )

    private fun decodeInteraction(index: Int, o: JsonObject): LayerInteraction = LayerInteraction(
        canSelect = booleanField(o, "CanSelect", true, index, "Interaction.CanSelect"),
        canCatch = booleanField(o, "CanCatch", true, index, "Interaction.CanCatch"),
        canEdit = booleanField(o, "CanEdit", true, index, "Interaction.CanEdit"),
    )

    private fun decodeRenderer(index: Int, o: JsonObject): UniqueValueRendererInfo {
        val defaultSymbol = when (val element = o["DefaultSymbol"]) {
            null, is JsonNull -> null
            is JsonObject -> decodeSymbol(index, element, "Renderer.DefaultSymbol")
            else -> failField(index, "Renderer.DefaultSymbol", element)
        }
        val keyFieldName = stringField(o, "KeyFieldName", null, index, "Renderer.KeyFieldName")
        val symbols = when (val element = o["Symbols"]) {
            null, is JsonNull -> emptyMap()
            is JsonObject -> element.entries.associate { (key, value) ->
                if (value !is JsonObject) {
                    failField(index, "Renderer.Symbols.$key", value)
                }
                key to decodeSymbol(index, value, "Renderer.Symbols.$key")
            }
            else -> failField(index, "Renderer.Symbols", element)
        }
        return UniqueValueRendererInfo(
            defaultSymbol = defaultSymbol,
            keyFieldName = keyFieldName,
            symbols = symbols,
            useRawJson = booleanField(o, "UseRawJson", false, index, "Renderer.UseRawJson"),
            rawJson = stringField(o, "RawJson", null, index, "Renderer.RawJson"),
        )
    }

    private fun decodeSymbol(index: Int, o: JsonObject, prefix: String): SymbolInfo = SymbolInfo(
        arrow = intField(o, "Arrow", 0, index, "$prefix.Arrow"),
        fillColor = colorField(o, "FillColor", MbColor.GREEN, index, "$prefix.FillColor"),
        fillStyle = intField(o, "FillStyle", 6, index, "$prefix.FillStyle"),
        lineColor = colorField(o, "LineColor", MbColor.RED, index, "$prefix.LineColor"),
        lineStyle = intField(o, "LineStyle", 5, index, "$prefix.LineStyle"),
        outlineWidth = doubleField(o, "OutlineWidth", 2.0, index, "$prefix.OutlineWidth"),
        pointStyle = intField(o, "PointStyle", 0, index, "$prefix.PointStyle"),
        size = doubleField(o, "Size", 6.0, index, "$prefix.Size"),
    )

    private fun decodeFields(layerIndex: Int, element: JsonElement?): List<FieldInfo> = when {
        element == null || element is JsonNull -> emptyList()
        element is JsonArray -> element.mapIndexed { fieldIndex, item ->
            if (item !is JsonObject) {
                failField(layerIndex, "Fields[$fieldIndex]", item)
            }
            val prefix = "Fields[$fieldIndex]"
            FieldInfo(
                displayName = stringField(item, "DisplayName", "", layerIndex, "$prefix.DisplayName") ?: "",
                name = stringField(item, "Name", null, layerIndex, "$prefix.Name"),
                type = intField(item, "Type", 0, layerIndex, "$prefix.Type"),
            )
        }
        else -> failField(layerIndex, "Fields", element)
    }

    private fun decodeLabels(layerIndex: Int, element: JsonElement?): List<LabelInfo> = when {
        element == null || element is JsonNull -> emptyList()
        element is JsonArray -> element.mapIndexed { labelIndex, item ->
            if (item !is JsonObject) {
                failField(layerIndex, "Labels[$labelIndex]", item)
            }
            decodeLabel(layerIndex, item, "Labels[$labelIndex]")
        }
        else -> failField(layerIndex, "Labels", element)
    }

    private fun decodeLabel(layerIndex: Int, o: JsonObject, prefix: String): LabelInfo = LabelInfo(
        allowOverlap = booleanField(o, "AllowOverlap", false, layerIndex, "$prefix.AllowOverlap"),
        allowRepeat = booleanField(o, "AllowRepeat", false, layerIndex, "$prefix.AllowRepeat"),
        backgroundColor = colorField(o, "BackgroundColor", MbColor.TRANSPARENT, layerIndex, "$prefix.BackgroundColor"),
        bold = booleanField(o, "Bold", false, layerIndex, "$prefix.Bold"),
        deconflictionStrategy = intField(o, "DeconflictionStrategy", 1, layerIndex, "$prefix.DeconflictionStrategy"),
        expression = stringField(o, "Expression", null, layerIndex, "$prefix.Expression"),
        fontColor = colorField(o, "FontColor", MbColor.BLACK, layerIndex, "$prefix.FontColor"),
        fontFamily = stringField(o, "FontFamily", null, layerIndex, "$prefix.FontFamily"),
        fontSize = doubleField(o, "FontSize", 10.0, layerIndex, "$prefix.FontSize"),
        haloColor = colorField(o, "HaloColor", MbColor.CORNSILK, layerIndex, "$prefix.HaloColor"),
        haloWidth = doubleField(o, "HaloWidth", 1.5, layerIndex, "$prefix.HaloWidth"),
        italic = booleanField(o, "Italic", false, layerIndex, "$prefix.Italic"),
        layout = intField(o, "Layout", 0, layerIndex, "$prefix.Layout"),
        minScale = doubleField(o, "MinScale", 0.0, layerIndex, "$prefix.MinScale"),
        outlineColor = colorField(o, "OutlineColor", MbColor.TRANSPARENT, layerIndex, "$prefix.OutlineColor"),
        outlineWidth = doubleField(o, "OutlineWidth", 0.0, layerIndex, "$prefix.OutlineWidth"),
        repeatDistance = intField(o, "RepeatDistance", 100, layerIndex, "$prefix.RepeatDistance"),
        whereClause = stringField(o, "WhereClause", "", layerIndex, "$prefix.WhereClause") ?: "",
        useRawJson = booleanField(o, "UseRawJson", false, layerIndex, "$prefix.UseRawJson"),
        rawJson = stringField(o, "RawJson", null, layerIndex, "$prefix.RawJson"),
    )

    // ---- 叶子字段读取 ----

    private fun stringField(
        o: JsonObject,
        key: String,
        default: String?,
        index: Int,
        field: String,
    ): String? {
        val element = o[key] ?: return default
        if (element is JsonNull) {
            return default
        }
        if (element !is JsonPrimitive) {
            failField(index, field, element)
        }
        // Newtonsoft 会把数字/布尔隐式转成字符串；这里保持一致，避免把桌面能读的文件判成损坏
        return element.content
    }

    private fun booleanField(o: JsonObject, key: String, default: Boolean, index: Int, field: String): Boolean {
        val element = o[key] ?: return default
        if (element is JsonNull) {
            failField(index, field, element)
        }
        if (element !is JsonPrimitive) {
            failField(index, field, element)
        }
        element.booleanOrNull?.let { return it }
        return when (element.content.trim().lowercase()) {
            "true", "1" -> true
            "false", "0" -> false
            else -> failField(index, field, element)
        }
    }

    private fun doubleField(o: JsonObject, key: String, default: Double, index: Int, field: String): Double {
        val element = o[key] ?: return default
        if (element is JsonNull) {
            failField(index, field, element)
        }
        if (element !is JsonPrimitive) {
            failField(index, field, element)
        }
        return element.content.toDoubleOrNull() ?: failField(index, field, element)
    }

    /**
     * 整数字段。
     *
     * 与 SelectedIndex 不同：其它 int 字段在 .NET 里允许 `1.0` 这种整数值的浮点 token
     * （Newtonsoft 会转成 int），这里同样接受，只在有小数部分时判类型错误。
     */
    private fun intField(o: JsonObject, key: String, default: Int, index: Int, field: String): Int {
        val element = o[key] ?: return default
        if (element is JsonNull) {
            failField(index, field, element)
        }
        if (element !is JsonPrimitive) {
            failField(index, field, element)
        }
        val content = element.content
        content.toIntOrNull()?.let { return it }
        val asDouble = content.toDoubleOrNull() ?: failField(index, field, element)
        if (asDouble % 1.0 != 0.0 || asDouble < Int.MIN_VALUE || asDouble > Int.MAX_VALUE) {
            failField(index, field, element)
        }
        return asDouble.toInt()
    }

    private fun colorField(
        o: JsonObject,
        key: String,
        default: MbColor,
        layerIndex: Int,
        field: String,
    ): MbColor {
        val element = o[key] ?: return default
        if (element is JsonNull) {
            fail(
                code = LayersErrorCode.COLOR_IS_NULL,
                message = "$field 为 null",
                index = layerIndex,
                field = field,
                detail = "$field 为 null",
            )
        }
        if (element !is JsonPrimitive) {
            failField(layerIndex, field, element)
        }
        if (!element.isString) {
            failField(layerIndex, field, element)
        }
        val parsed = DotNetColorParser.parse(element.content)
        parsed.unknownName?.let { raw ->
            warnings += LayersWarning.UnknownColorName(layerIndex, field, raw)
        }
        return parsed.color
    }
}
