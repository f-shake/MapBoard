package com.fshake.mapboard.data.project

import android.annotation.SuppressLint
import com.fshake.mapboard.contract.layers.LayersCodec
import com.fshake.mapboard.contract.layers.LayersDecodeResult
import com.fshake.mapboard.contract.pkg.MbmpkgReader
import com.fshake.mapboard.contract.pkg.PackageErrorCode
import com.fshake.mapboard.contract.pkg.PackageInspection
import com.fshake.mapboard.contract.pkg.PackageInspectionException
import com.fshake.mapboard.contract.pkg.PackageInspectionResult
import com.fshake.mapboard.data.util.AtomicFile
import com.fshake.mapboard.domain.error.ProjectError
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipFile
import javax.inject.Inject
import timber.log.Timber

/**
 * `.mbmpkg` 导入：校验 → 解包到临时目录 → 原子替换。
 *
 * 全是 `java.io` 与 `java.util.zip`，因此能在 JVM 里把“非 zip / 缺库 / 写失败回滚”
 * 这些分支全部跑一遍（设备上很难造这些失败）。
 *
 * 只搬两个根级条目：`layers.json` 与 `layers.geodatabase`。现版包里也只有这两个，
 * 其余条目一律忽略——不认识的条目搬进来只会增加下次读取的歧义。
 */
class MbmpkgImporter @Inject constructor(private val paths: ProjectPaths) {

    /** 返回 null 表示导入成功。 */
    @SuppressLint("UsableSpace")
    fun import(file: File, packageName: String?): ProjectError? {
        when (val inspection = PackageInspection.inspect(file)) {
            is PackageInspectionResult.Invalid -> return inspection.error.toProjectError()
            is PackageInspectionResult.Valid -> {
                if (!inspection.contents.hasGeodatabase) {
                    return ProjectError.NoGeodatabase
                }
            }
        }
        if (paths.dataDir.usableSpace < requiredSpace(file)) {
            return ProjectError.NoSpace
        }

        val temp = File(paths.importTmpRoot, UUID.randomUUID().toString())
        try {
            if (!temp.mkdirs()) {
                return ProjectError.ReplaceFailed("无法创建临时目录")
            }
            extract(file, temp)
            val decodeFailure = decodeCheck(File(temp, ProjectPaths.LAYERS_JSON))
            if (decodeFailure != null) {
                return decodeFailure
            }
            replace(temp)
            writeMeta(packageName)
            return null
        } catch (e: IOException) {
            Timber.w(e, "导入失败")
            return ProjectError.ReplaceFailed(e.message ?: e::class.java.simpleName)
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun extract(file: File, temp: File) {
        ZipFile(file).use { zip ->
            copyEntry(zip, MbmpkgReader.LAYERS_JSON, File(temp, ProjectPaths.LAYERS_JSON))
            copyEntry(zip, MbmpkgReader.GEODATABASE, File(temp, ProjectPaths.GEODATABASE))
        }
    }

    private fun copyEntry(zip: ZipFile, name: String, target: File) {
        val entry = zip.getEntry(name) ?: throw IOException("地图包里缺少 $name")
        zip.getInputStream(entry).use { input ->
            target.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
        }
        if (target.length() != entry.size) {
            throw IOException("$name 解包不完整（${target.length()} / ${entry.size}）")
        }
    }

    private fun decodeCheck(layersJson: File): ProjectError? =
        when (val decoded = LayersCodec.decode(layersJson)) {
            is LayersDecodeResult.Success -> null
            is LayersDecodeResult.Failure -> ProjectError.LayersDecode(decoded.error.userMessage())
        }

    /**
     * 替换：旧工程先改名成回滚点，新目录改名到位；失败则把旧工程放回原位。
     * 顺序不能反——先删旧工程再搬新的，一旦搬失败就什么都没了。
     *
     * 这里**不删**回滚点：新工程能不能读出来要等调用方回读一次才知道，
     * 那之前就把旧工程删掉的话，“替换成功但读不出来”会连旧工程一起丢。
     * 回读成功调 [commitImport]，失败调 [rollbackImport]。
     */
    private fun replace(temp: File) {
        paths.ensure()
        paths.backupRoot.deleteRecursively()
        if (paths.root.exists() && !paths.root.renameTo(paths.backupRoot)) {
            throw IOException("无法备份原工程")
        }
        if (!temp.renameTo(paths.root)) {
            if (paths.backupRoot.exists()) {
                paths.backupRoot.renameTo(paths.root)
            }
            throw IOException("无法写入新工程")
        }
    }

    /** 新工程已回读成功，丢掉回滚点。 */
    fun commitImport() {
        runCatching { paths.backupRoot.deleteRecursively() }
    }

    /** 新工程回读失败，把旧工程放回来。 */
    fun rollbackImport() {
        runCatching {
            paths.root.deleteRecursively()
            if (paths.backupRoot.exists()) {
                paths.backupRoot.renameTo(paths.root)
            }
        }.onFailure { Timber.w(it, "回滚原工程失败") }
    }

    private fun writeMeta(packageName: String?) {
        val name = packageName?.trim()?.takeIf { it.isNotEmpty() } ?: "未命名工程"
        val json = """{"packageName":"${name.replace("\\", "\\\\").replace("\"", "\\\"")}","importedAt":${System.currentTimeMillis()}}"""
        runCatching { AtomicFile.writeText(paths.metaFile, json) }
            .onFailure { Timber.w(it, "工程元数据写入失败") }
    }

    /** 需要 ≈ 压缩包两倍的空间（解包 + 替换时的回滚点），再加 16 MB 余量。 */
    private fun requiredSpace(file: File): Long = file.length() * 2 + 16L * 1024 * 1024

    private fun PackageInspectionException.toProjectError(): ProjectError = when (code) {
        PackageErrorCode.NOT_FOUND, PackageErrorCode.EMPTY, PackageErrorCode.NOT_ZIP -> ProjectError.NotZip
        PackageErrorCode.MISSING_LAYERS_JSON -> ProjectError.NoLayersJson
        PackageErrorCode.UNSAFE_ENTRY -> ProjectError.UnsafeEntry(entryName.orEmpty())
        PackageErrorCode.MISSING_DATA_SOURCE -> ProjectError.NoGeodatabase
        PackageErrorCode.LAYERS_UNREADABLE -> ProjectError.LayersDecode(detail.orEmpty())
        PackageErrorCode.BLANK_LAYER_NAME,
        PackageErrorCode.DUPLICATE_LAYER_NAME,
        -> ProjectError.LayersDecode(userMessage())
    }
}
