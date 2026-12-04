package com.fshake.mapboard.contract.pkg

import java.io.File
import java.util.zip.ZipFile

/**
 * .mbmpkg 的只读 zip 访问。
 *
 * A1 只做四件事：列出条目、取根级 `layers.json` 字节、判断有没有 `layers.geodatabase`、
 * 收集根级 `.shp` 的基名。不解包、不写回、不碰临时目录（解包属于 A2 的导入提交/回滚）。
 */
object MbmpkgReader {

    /**
     * 一次 zip 读取的结果。
     *
     * [unsafeEntryName] 非 null 表示存在路径不安全的条目（含 `..`、以 `/` 开头、带盘符）；
     * A1 不解包，但先把校验放在契约层，避免 A2 解包时才发现。
     */
    data class ZipContents(
        val entryNames: List<String>,
        val layersJsonBytes: ByteArray?,
        val hasGeodatabase: Boolean,
        val shapefileBaseNames: Set<String>,
        val unsafeEntryName: String?,
    )

    /**
     * 读取 zip 的结构。
     *
     * 文件不是合法 zip 时抛 [java.util.zip.ZipException] 或 [java.io.IOException]，
     * 由 [PackageInspection] 转成 `NOT_ZIP`。
     */
    fun read(file: File): ZipContents {
        ZipFile(file).use { zip ->
            val entries = zip.entries().toList().filterNot { it.isDirectory }
            val names = entries.map { it.name }
            val layersEntry = entries.firstOrNull { it.name == LAYERS_JSON }
            val layersJsonBytes = layersEntry?.let { entry ->
                zip.getInputStream(entry).use { it.readBytes() }
            }
            return ZipContents(
                entryNames = names,
                layersJsonBytes = layersJsonBytes,
                hasGeodatabase = names.any { it == GEODATABASE },
                shapefileBaseNames = shapefileBaseNames(names),
                unsafeEntryName = findUnsafeEntry(names),
            )
        }
    }

    /** 根级条目：不含路径分隔符。 */
    fun isRootEntry(name: String): Boolean = !name.contains('/') && !name.contains('\\')

    /** 找出第一个路径不安全的条目名（含 `..`、`/` 开头、盘符）；没有返回 null。 */
    fun findUnsafeEntry(names: List<String>): String? = names.firstOrNull { isUnsafeEntry(it) }

    /** 根级 `.shp` 的基名集合（原样大小写，供导入侧比对）。 */
    fun shapefileBaseNames(names: List<String>): Set<String> = names
        .asSequence()
        .filter { isRootEntry(it) && it.length > 4 && it.endsWith(".shp", ignoreCase = true) }
        .map { it.substring(0, it.length - 4) }
        .toSet()

    private fun isUnsafeEntry(name: String): Boolean {
        val normalized = name.replace('\\', '/')
        if (normalized.startsWith('/')) {
            return true
        }
        if (normalized.length >= 2 && normalized[1] == ':' &&
            (normalized[0] in 'a'..'z' || normalized[0] in 'A'..'Z')
        ) {
            return true
        }
        return normalized.contains("..")
    }

    /** 根级 `layers.json` 的固定名字（必须是根级、必须是文件，不是 `x/layers.json`）。 */
    const val LAYERS_JSON: String = "layers.json"

    /** 现代包里的移动地理数据库条目名。 */
    const val GEODATABASE: String = "layers.geodatabase"
}
