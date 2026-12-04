package com.fshake.mapboard.contract.pkg

import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.contract.layers.LayerInfo
import java.io.File
import java.io.IOException

/**
 * .mbmpkg 的只读检查，校验顺序逐条照抄 .NET `PackageInspection`：
 *
 * 1. 文件不存在 → 2. 文件为空 → 3. 不是 zip/损坏 → 4. 缺根级 layers.json →
 * 5. layers.json 解不开 → 6. 图层名为空 → 7. 图层名重复 → 8. 缺数据源。
 *
 * A1 额外加一条 .NET 没有的防御：条目名路径不安全 → [PackageErrorCode.UNSAFE_ENTRY]。
 * 不校验库能否打开、表是否存在/齐全（.NET 同样留到替换阶段）。
 */
object PackageInspection {

    fun inspect(file: File): PackageInspectionResult {
        val packageName = file.name
        if (!file.exists()) {
            return invalid(PackageErrorCode.NOT_FOUND, packageName)
        }
        if (file.length() == 0L) {
            return invalid(PackageErrorCode.EMPTY, packageName)
        }

        val contents = try {
            MbmpkgReader.read(file)
        } catch (e: IOException) {
            return invalid(PackageErrorCode.NOT_ZIP, packageName, detail = e.message ?: e::class.java.name, cause = e)
        } catch (e: IllegalArgumentException) {
            return invalid(PackageErrorCode.NOT_ZIP, packageName, detail = e.message ?: e::class.java.name, cause = e)
        }

        contents.unsafeEntryName?.let { entry ->
            return invalid(PackageErrorCode.UNSAFE_ENTRY, packageName, entryName = entry)
        }

        val layersJsonBytes = contents.layersJsonBytes
            ?: return invalid(PackageErrorCode.MISSING_LAYERS_JSON, packageName)

        val project = when (val decoded = LayersCodec.decode(layersJsonBytes, path = packageName)) {
            is LayersDecodeResult.Success -> decoded.project
            is LayersDecodeResult.Failure -> return invalid(
                PackageErrorCode.LAYERS_UNREADABLE,
                packageName,
                detail = "${decoded.error.code.name}: ${decoded.error.message}",
                cause = decoded.error,
            )
        }

        val blankLayer = project.layers.firstOrNull { it.name.isNullOrBlank() }
        if (blankLayer != null) {
            return invalid(PackageErrorCode.BLANK_LAYER_NAME, packageName)
        }

        val duplicate = findDuplicateName(project.layers)
        if (duplicate != null) {
            return invalid(PackageErrorCode.DUPLICATE_LAYER_NAME, packageName, layerName = duplicate)
        }

        if (!contents.hasGeodatabase) {
            val missing = project.layers.firstOrNull { layer ->
                val name = layer.name.orEmpty()
                contents.shapefileBaseNames.none { it.equals(name, ignoreCase = true) }
            }
            if (missing != null) {
                return invalid(PackageErrorCode.MISSING_DATA_SOURCE, packageName, layerName = missing.name)
            }
        }

        return PackageInspectionResult.Valid(
            PackageContents(
                entryNames = contents.entryNames,
                layersJsonBytes = layersJsonBytes,
                hasGeodatabase = contents.hasGeodatabase,
                shapefileBaseNames = contents.shapefileBaseNames,
            ),
        )
    }

    private fun findDuplicateName(layers: List<LayerInfo>): String? {
        val seen = HashSet<String>()
        for (layer in layers) {
            val name = layer.name ?: continue
            if (!seen.add(name)) {
                return name
            }
        }
        return null
    }

    private fun invalid(
        code: PackageErrorCode,
        packageName: String,
        detail: String? = null,
        cause: Throwable? = null,
        layerName: String? = null,
        entryName: String? = null,
    ): PackageInspectionResult.Invalid = PackageInspectionResult.Invalid(
        PackageInspectionException(
            code = code,
            packageName = packageName,
            detail = detail,
            cause = cause,
            layerName = layerName,
            entryName = entryName,
        ),
    )
}

/**
 * 计划 §4.4 里写的名字是 `PackageInspector`，§5.3 的类清单写的是 `PackageInspection`；
 * 两个名字都保留，避免 A2 引用到一半发现对不上。
 */
object PackageInspector {
    fun inspect(file: File): PackageInspectionResult = PackageInspection.inspect(file)
}
