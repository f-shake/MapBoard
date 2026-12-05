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
import com.fshake.mapboard.domain.model.ImportProgress
import com.fshake.mapboard.domain.model.ImportStage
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
 *
 * 进度上报只承诺“同一个阶段内 doneBytes 单调不减”：换阶段时 totalBytes 的含义会变
 * （解包看两个条目解压后的大小，替换与解码没有字节口径，直接沿用解包总量），
 * 所以界面应当按 stage 显示“正在干什么”，不要拿跨阶段的 fraction 拼一条总进度条。
 */
class MbmpkgImporter @Inject constructor(private val paths: ProjectPaths) {

    /** 返回 null 表示导入成功；[onProgress] 在调用线程上同步回调。 */
    @SuppressLint("UsableSpace")
    fun import(
        file: File,
        packageName: String?,
        onProgress: (ImportProgress) -> Unit = {},
    ): ProjectError? {
        // 第一报：还没读到文件就先切到“正在检查”，否则界面在读取阶段完全没有反馈
        onProgress(ImportProgress(ImportStage.INSPECTING))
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
            val extracted = extract(file, temp, onProgress)
            // 解包完立刻报 DECODING：解码本身只要几毫秒，但界面得知道“已经不在解包了”
            onProgress(ImportProgress(ImportStage.DECODING, extracted, extracted))
            val decodeFailure = decodeCheck(File(temp, ProjectPaths.LAYERS_JSON))
            if (decodeFailure != null) {
                return decodeFailure
            }
            onProgress(ImportProgress(ImportStage.REPLACING, extracted, extracted))
            replace(temp)
            // 替换成功再报一次：界面靠这次回调结束“正在替换”，不然会一直停在替换前的状态
            onProgress(ImportProgress(ImportStage.REPLACING, extracted, extracted))
            writeMeta(packageName)
            return null
        } catch (e: IOException) {
            Timber.w(e, "导入失败")
            return ProjectError.ReplaceFailed(e.message ?: e::class.java.simpleName)
        } finally {
            temp.deleteRecursively()
        }
    }

    /**
     * 解包两个根级条目，返回本次写入的累计字节数。
     *
     * 总量取两个 `ZipEntry.size` 之和，而不是压缩包自身大小：解压后的大小才与实际写盘
     * 的字节一一对应，这样最后一个条目结束时必然正好报满，进度条不会停在 90% 上。
     */
    private fun extract(file: File, temp: File, onProgress: (ImportProgress) -> Unit): Long =
        ZipFile(file).use { zip ->
            val total = listOf(MbmpkgReader.LAYERS_JSON, MbmpkgReader.GEODATABASE)
                .sumOf { name -> zip.getEntry(name)?.size?.coerceAtLeast(0L) ?: 0L }
            var done = 0L
            var reported = 0L
            val onBytes: (Long) -> Unit = { bytes ->
                done += bytes
                val shown = clampDone(done, total)
                // 同一个 stage 内只能前进：界面直接拿 doneBytes 画进度条，回退会看到条往回缩
                if (shown - reported >= PROGRESS_STEP_BYTES) {
                    reported = shown
                    onProgress(ImportProgress(ImportStage.EXTRACTING, shown, total))
                }
            }
            try {
                copyEntry(zip, MbmpkgReader.LAYERS_JSON, File(temp, ProjectPaths.LAYERS_JSON), onBytes)
                copyEntry(zip, MbmpkgReader.GEODATABASE, File(temp, ProjectPaths.GEODATABASE), onBytes)
            } catch (e: IOException) {
                // 出错也先把“正在解包”报出去：界面停在这一阶段，而不是退回“正在检查”
                onProgress(ImportProgress(ImportStage.EXTRACTING, clampDone(done, total), total))
                throw e
            }
            // 最后一块通常凑不满 64 KiB，收尾补一次满格，保证 doneBytes == totalBytes
            val finished = if (total > 0) total else done
            onProgress(ImportProgress(ImportStage.EXTRACTING, finished, finished))
            finished
        }

    /** 搬一个条目，边搬边把本次读到的字节数交给 [onBytes]；写完核对长度，防止解包被截断。 */
    private fun copyEntry(zip: ZipFile, name: String, target: File, onBytes: (Long) -> Unit) {
        val entry = zip.getEntry(name) ?: throw IOException("地图包里缺少 $name")
        zip.getInputStream(entry).use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var read = input.read(buffer)
                while (read >= 0) {
                    output.write(buffer, 0, read)
                    onBytes(read.toLong())
                    read = input.read(buffer)
                }
            }
        }
        if (target.length() != entry.size) {
            throw IOException("$name 解包不完整（${target.length()} / ${entry.size}）")
        }
    }

    /**
     * 条目大小缺失（`ZipEntry.size` 为负）时按 0 计，累计值再夹到总量上，
     * 免得“压缩包里的声明大小不可信”把进度推过 100%。
     */
    private fun clampDone(done: Long, total: Long): Long =
        if (total > 0) done.coerceAtMost(total) else done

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

    private companion object {
        /**
         * 解包进度上报步长。
         *
         * 64 KiB 是“看得出在动”与“别刷爆主线程”之间的折中：一亿字节的包上报约 1500 次，
         * 再小就会让负责节流的界面层做无用的合并。
         */
        const val PROGRESS_STEP_BYTES: Long = 64L * 1024
    }
}
