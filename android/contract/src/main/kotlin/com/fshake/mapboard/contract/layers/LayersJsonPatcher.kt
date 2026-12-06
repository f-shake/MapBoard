package com.fshake.mapboard.contract.layers

import com.fshake.mapboard.contract.ContractJson
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonUnquotedLiteral
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 对 layers.json 的定点改写。
 *
 * 为什么不走“解码成模型再序列化回去”：`:contract` 的模型是只读视图，只认识自己需要的键；
 * 桌面端的 `layers.json` 里还有本端不认识的东西（将来的新键、`RawJson` 里的自定义脚本、
 * `MapViewExtentJson` 这种双重编码）。用模型回写等于把不认识的键统统丢掉——一份手机改过的
 * 配置回到桌面就残了。
 *
 * 所以这里做的是**JSON 树编辑**：只替换目标节点，其余节点原样保留（键序也不动）。
 */
object LayersJsonPatcher {

    /** 一条改写指令。找不到对应图层时静默跳过——图层可能在写回前已被新包换掉。 */
    sealed interface Patch {

        /** 可见性写回 `LayerVisible`。 */
        data class SetVisible(val sourceName: String, val visible: Boolean) : Patch

        /** 分组写回 `Group`；null 表示移出分组。 */
        data class SetGroup(val sourceName: String, val group: String?) : Patch

        /** 图层顺序：按给定的 SourceName 顺序重排 `Layers` 数组。 */
        data class SetOrder(val sourceNames: List<String>) : Patch

        /**
         * 符号颜色：`key` 为 null 时改 `Renderer.DefaultSymbol`，否则改 `Renderer.Symbols[key]`。
         *
         * [argb] 按 .NET 的 8 位十六进制写（`#AARRGGBB`），与文件里已有写法同一种文法。
         */
        data class SetSymbolColor(val sourceName: String, val key: String?, val argb: Int) : Patch

        /** 点直径/字号类的大小（`Size`）。 */
        data class SetSymbolSize(val sourceName: String, val key: String?, val size: Double) : Patch

        /** 线宽/轮廓宽（`OutlineWidth`）。 */
        data class SetSymbolWidth(val sourceName: String, val key: String?, val width: Double) : Patch

        /** 分类字段（`Renderer.KeyFieldName`）；null 表示退回单色。 */
        data class SetClassifyField(val sourceName: String, val field: String?) : Patch

        /**
         * 标注：整段替换 `Labels`。
         *
         * [enabled] 为假时写空数组（等价“关标注”）；[field] 非空且原本没有标注时用它生成
         * Arcade 表达式 `$feature.<字段>`，[fontSize] 非空时改字号。
         */
        data class SetLabels(
            val sourceName: String,
            val enabled: Boolean,
            val field: String? = null,
            val fontSize: Double? = null,
        ) : Patch

        /** 视点：写回 `MapViewExtentJson`（双重编码字符串，沿用 .NET 的形态）。 */
        data class SetViewpoint(val extent: MapViewExtent) : Patch

        /** 当前选中图层下标。 */
        data class SetSelectedIndex(val index: Int) : Patch

        /**
         * 删除一个图层：从 `Layers` 数组里摘掉对应对象，其余节点原样保留。
         *
         * `SelectedIndex` 跟着挪：指向被删项时置 -1（没有选中），排在其后的减一。
         * 只改这个下标，不碰别的键——桌面端下一次打开时它仍然是“同一个图层被选中”。
         */
        data class RemoveLayer(val sourceName: String) : Patch
    }

    /** 应用一组指令；[original] 是原文件文本，返回新文本。解析失败时抛 [IllegalArgumentException]。 */
    fun apply(original: String, patches: List<Patch>): String {
        val body = original.removePrefix("\uFEFF")
        val parsed = try {
            ContractJson.parseToJsonElement(body)
        } catch (e: Exception) {
            throw IllegalArgumentException("layers.json 无法解析：${e.message}", e)
        }
        var root = parsed as? JsonObject
            ?: throw IllegalArgumentException("layers.json 根节点不是对象")
        val before = root

        // 顺序要基于“写回前的当前顺序”算一次，其它指令都按 SourceName 定位，互不影响
        patches.forEach { patch ->
            root = when (patch) {
                is Patch.SetVisible -> updateLayer(root, patch.sourceName) { layer ->
                    layer.putBoolean(KEY_LAYER_VISIBLE, patch.visible)
                }

                is Patch.SetGroup -> updateLayer(root, patch.sourceName) { layer ->
                    layer.putStringOrNull(KEY_GROUP, patch.group)
                }

                is Patch.SetOrder -> reorder(root, patch.sourceNames)

                is Patch.SetSymbolColor -> updateSymbol(root, patch.sourceName, patch.key) { symbol ->
                    symbol.putString(KEY_FILL_COLOR, argbToDotNet(patch.argb))
                    symbol.putString(KEY_LINE_COLOR, argbToDotNet(patch.argb))
                }

                is Patch.SetSymbolSize -> updateSymbol(root, patch.sourceName, patch.key) { symbol ->
                    symbol.putNumber(KEY_SIZE, patch.size)
                }

                is Patch.SetSymbolWidth -> updateSymbol(root, patch.sourceName, patch.key) { symbol ->
                    symbol.putNumber(KEY_OUTLINE_WIDTH, patch.width)
                }

                is Patch.SetClassifyField -> updateRenderer(root, patch.sourceName) { renderer ->
                    renderer.putStringOrNull(KEY_KEY_FIELD_NAME, patch.field)
                }

                is Patch.SetLabels -> updateLayer(root, patch.sourceName) { layer ->
                    layer[KEY_LABELS] = buildLabels(layer[KEY_LABELS], patch)
                }

                is Patch.SetViewpoint -> root.putString(
                    KEY_MAP_VIEW_EXTENT_JSON,
                    encodeExtent(patch.extent),
                )

                is Patch.SetSelectedIndex -> root.putNumber(KEY_SELECTED_INDEX, patch.index.toDouble())

                is Patch.RemoveLayer -> removeLayer(root, patch.sourceName)
            }
        }
        // 什么都没变就原样返回：写回方据此判断“不必写盘、不必留备份”。
        // 比较的是 JSON 树（JsonArray 的相等性是按顺序的，重排能正确判为变化）。
        return if (root == before) original else OutputJson.encodeToString(JsonElement.serializer(), root)
    }

    // ---- 定位与替换 ----

    private fun updateLayer(
        root: JsonObject,
        sourceName: String,
        transform: (MutableMap<String, JsonElement>) -> Unit,
    ): JsonObject {
        val layers = root[KEY_LAYERS] as? JsonArray ?: return root
        var changed = false
        val newLayers = layers.map { element ->
            val layer = element as? JsonObject ?: return@map element
            if (layer.sourceNameOf() != sourceName) {
                return@map element
            }
            changed = true
            val mutable = layer.toMutableMap()
            transform(mutable)
            JsonObject(mutable)
        }
        return if (changed) withLayers(root, newLayers) else root
    }

    private fun updateRenderer(
        root: JsonObject,
        sourceName: String,
        transform: (MutableMap<String, JsonElement>) -> Unit,
    ): JsonObject = updateLayer(root, sourceName) { layer ->
        val renderer = (layer[KEY_RENDERER] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        transform(renderer)
        layer[KEY_RENDERER] = JsonObject(renderer)
    }

    private fun updateSymbol(
        root: JsonObject,
        sourceName: String,
        key: String?,
        transform: (MutableMap<String, JsonElement>) -> Unit,
    ): JsonObject = updateRenderer(root, sourceName) { renderer ->
        if (key == null) {
            val symbol = (renderer[KEY_DEFAULT_SYMBOL] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            transform(symbol)
            renderer[KEY_DEFAULT_SYMBOL] = JsonObject(symbol)
        } else {
            val symbols = (renderer[KEY_SYMBOLS] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            val symbol = (symbols[key] as? JsonObject)?.toMutableMap() ?: mutableMapOf()
            transform(symbol)
            symbols[key] = JsonObject(symbol)
            renderer[KEY_SYMBOLS] = JsonObject(symbols)
        }
    }

    private fun reorder(root: JsonObject, sourceNames: List<String>): JsonObject {
        val layers = root[KEY_LAYERS] as? JsonArray ?: return root
        val bySource = layers.mapNotNull { element ->
            (element as? JsonObject)?.let { layer -> layer.sourceNameOf()?.let { it to element } }
        }.toMap()
        val ordered = ArrayList<JsonElement>(layers.size)
        sourceNames.forEach { name -> bySource[name]?.let(ordered::add) }
        // 没在顺序表里的（新包兜底的图层、缺 SourceName 的坏条目）保持原相对顺序排在后面
        layers.forEach { element -> if (element !in ordered) ordered += element }
        return withLayers(root, ordered)
    }

    /**
     * 删除一个图层，并把 `SelectedIndex` 一起挪好。
     *
     * 找不到该图层时原样返回：写回方据此判定“没变化”，于是不写盘、不留备份。
     * 只删 `Layers` 里的那一个对象，兄弟对象的键与顺序都不动。
     */
    private fun removeLayer(root: JsonObject, sourceName: String): JsonObject {
        val layers = root[KEY_LAYERS] as? JsonArray ?: return root
        val removedIndex = layers.indexOfFirst { element ->
            (element as? JsonObject)?.sourceNameOf() == sourceName
        }
        if (removedIndex < 0) {
            return root
        }
        val remaining = layers.filterIndexed { index, _ -> index != removedIndex }
        val selected = readSelectedIndex(root)
        val next = when {
            selected < 0 -> selected
            selected == removedIndex -> -1
            selected > removedIndex -> selected - 1
            else -> selected
        }
        val trimmed = withLayers(root, remaining)
        return if (next == selected) trimmed else trimmed.putNumber(KEY_SELECTED_INDEX, next.toDouble())
    }

    /** 读 `SelectedIndex` 的整数；缺失、null 或非整数 token 都按 0（与 LayersCodec 的缺省一致）。 */
    private fun readSelectedIndex(root: JsonObject): Int {
        val element = root[KEY_SELECTED_INDEX] ?: return 0
        if (element is JsonNull) {
            return 0
        }
        return (element as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
    }

    private fun buildLabels(existing: JsonElement?, patch: Patch.SetLabels): JsonArray {
        if (!patch.enabled) {
            return JsonArray(emptyList())
        }
        val current = existing as? JsonArray
        val first = current?.firstOrNull() as? JsonObject
        val base = first?.toMutableMap() ?: mutableMapOf()
        patch.field?.let { field -> base.putString(KEY_EXPRESSION, "\$feature.$field") }
        patch.fontSize?.let { size -> base.putNumber(KEY_FONT_SIZE, size) }
        // 一条标注都没有、又没给字段：没有表达式等于没标注，返回空数组让界面提示“先选字段”
        if (base[KEY_EXPRESSION] == null) {
            return JsonArray(emptyList())
        }
        // 原本走 RawJson 的标注（桌面自定义脚本）不在这里改写：覆盖会静默破坏桌面的配置
        if (first != null && (first.putBooleanOrNull(KEY_USE_RAW_JSON) == true)) {
            return JsonArray(listOf(first))
        }
        return JsonArray(listOf(JsonObject(base)))
    }

    private fun withLayers(root: JsonObject, layers: List<JsonElement>): JsonObject =
        JsonObject(root.toMutableMap().apply { put(KEY_LAYERS, JsonArray(layers)) })

    private fun JsonObject.sourceNameOf(): String? {
        val element = this[KEY_SOURCE_NAME] ?: return null
        if (element !is JsonPrimitive || !element.isString) {
            return null
        }
        return element.content
    }

    // ---- 写叶子 ----

    private fun MutableMap<String, JsonElement>.putBoolean(key: String, value: Boolean) {
        put(key, JsonPrimitive(value))
    }

    private fun MutableMap<String, JsonElement>.putString(key: String, value: String) {
        put(key, JsonPrimitive(value))
    }

    private fun MutableMap<String, JsonElement>.putStringOrNull(key: String, value: String?) {
        put(key, if (value == null) JsonNull else JsonPrimitive(value))
    }

    private fun MutableMap<String, JsonElement>.putNumber(key: String, value: Double) {
        put(key, numberElement(value))
    }

    private fun JsonObject.putString(key: String, value: String): JsonObject =
        JsonObject(toMutableMap().apply { put(key, JsonPrimitive(value)) })

    private fun JsonObject.putNumber(key: String, value: Double): JsonObject =
        JsonObject(toMutableMap().apply { put(key, numberElement(value)) })

    private fun JsonObject.putBooleanOrNull(key: String): Boolean? {
        val element = this[key] as? JsonPrimitive ?: return null
        return element.content.toBooleanStrictOrNull()
    }

    /** 视点内层 JSON：与 `MapViewExtent.parseExtentJson` 的读取形态一致。 */
    private fun encodeExtent(extent: MapViewExtent): String = buildJsonObject {
        put("xmin", numberElement(extent.xmin))
        put("ymin", numberElement(extent.ymin))
        put("xmax", numberElement(extent.xmax))
        put("ymax", numberElement(extent.ymax))
        put(
            "spatialReference",
            buildJsonObject {
                put("wkid", extent.wkid)
                extent.latestWkid?.let { put("latestWkid", it) }
            },
        )
    }.toString()

    /**
     * 数字写成普通小数，不用科学计数法。
     *
     * `Double.toString()` 会把一百多万写成 `1.3965E7`——JSON 合法、.NET 也读得懂，但文件是给人
     * 看的，而且下次 diff 一整列都会变。
     */
    private fun plainNumber(value: Double): String {
        if (!value.isFinite()) {
            return "0"
        }
        return BigDecimal(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    }

    /**
     * 写成 JSON 数字而不是字符串。
     *
     * `JsonPrimitive("2")` 会输出带引号的 `"2"`，`SelectedIndex` 于是变成字符串 token，
     * 解码侧直接判成损坏，必须用未加引号的字面量。
     */
    @OptIn(ExperimentalSerializationApi::class)
    private fun numberElement(value: Double): JsonPrimitive = JsonUnquotedLiteral(plainNumber(value))

    private fun argbToDotNet(argb: Int): String = "#%08X".format(argb)

    /**
     * 写回时的排版：两空格缩进。
     *
     * 不用紧凑单行——27 个图层的文件压成一行之后，人没法看、git diff 也没法读；
     * 排版不影响 .NET 读回。
     */
    private val OutputJson: Json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    // ---- 键名（与 .NET 写盘一致，见 LayersCodec） ----

    private const val KEY_LAYERS = "Layers"
    private const val KEY_SOURCE_NAME = "SourceName"
    private const val KEY_LAYER_VISIBLE = "LayerVisible"
    private const val KEY_GROUP = "Group"
    private const val KEY_RENDERER = "Renderer"
    private const val KEY_DEFAULT_SYMBOL = "DefaultSymbol"
    private const val KEY_SYMBOLS = "Symbols"
    private const val KEY_KEY_FIELD_NAME = "KeyFieldName"
    private const val KEY_FILL_COLOR = "FillColor"
    private const val KEY_LINE_COLOR = "LineColor"
    private const val KEY_SIZE = "Size"
    private const val KEY_OUTLINE_WIDTH = "OutlineWidth"
    private const val KEY_LABELS = "Labels"
    private const val KEY_EXPRESSION = "Expression"
    private const val KEY_FONT_SIZE = "FontSize"
    private const val KEY_USE_RAW_JSON = "UseRawJson"
    private const val KEY_MAP_VIEW_EXTENT_JSON = "MapViewExtentJson"
    private const val KEY_SELECTED_INDEX = "SelectedIndex"
}
