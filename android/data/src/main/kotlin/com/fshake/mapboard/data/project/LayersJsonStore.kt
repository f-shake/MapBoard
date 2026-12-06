package com.fshake.mapboard.data.project

import com.fshake.mapboard.contract.layers.LayersJsonPatcher
import com.fshake.mapboard.data.util.AtomicFile
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import timber.log.Timber

/**
 * `layers.json` 的写回入口：树编辑、原子写、写前留备份。
 *
 * 为什么写回要留备份：这份文件是桌面端与手机共同编辑的唯一图层配置。手机上一次写坏的后果不是
 * “难看”，是图层、样式、分组一起没了。备份只在写回时产生（读不产生），最多留 [keepBackups] 份。
 *
 * 为什么整份重写而不是就地改字节：见 [LayersJsonPatcher] 的说明——只替换目标节点、其余原样保留，
 * 已经足够“不破坏不认识的字段”；再往下追求字节级 diff 没有收益。
 */
class LayersJsonStore(
    private val file: File,
    private val keepBackups: Int = DEFAULT_BACKUPS,
) {

    /** 备份只在有变化时产生，所以“有备份”本身就说明曾经被手机改过。 */
    fun backups(): List<File> = backupFiles()

    /**
     * 读-改-写必须串行：两个写回挨得近（连点两个开关）时各自读到旧内容、后写者覆盖先写者，
     * 前一次的可见性/顺序会静默丢失。锁只覆盖本进程，够用——同一份工程只会有一个应用实例。
     */
    private val writeLock = Any()

    /** 应用一组指令；返回是否真的写了盘（内容没变则不写，也不产生备份）。 */
    fun apply(patches: List<LayersJsonPatcher.Patch>): Boolean = synchronized(writeLock) {
        if (patches.isEmpty()) {
            return false
        }
        val original = readText() ?: return false
        val updated = LayersJsonPatcher.apply(original, patches)
        if (updated == original) {
            return false
        }
        backup()
        // 行尾沿用原文件：桌面端写的是 CRLF，我们写 LF 会让 git/桌面 diff 整篇标红，
        // 一次可见性开关等于把 47 万字节的文件全部改写一遍
        AtomicFile.writeText(file, matchLineEndings(original, updated))
        true
    }

    /** 原文件是 CRLF 就写回 CRLF；原文件是 LF 则保持 LF。 */
    private fun matchLineEndings(original: String, updated: String): String =
        if (original.contains("\r\n")) {
            updated.replace("\r\n", "\n").replace("\n", "\r\n")
        } else {
            updated
        }

    /** 当前文本；文件不存在返回 null。 */
    fun readText(): String? = if (file.isFile) file.readText(Charsets.UTF_8) else null

    /**
     * 把 [text] 落盘（迁移旧偏好、恢复备份都用它）。
     *
     * 与 [apply] 的区别：这里不做树编辑，调用方已经把整份内容算好了。
     */
    fun overwrite(text: String) = synchronized(writeLock) {
        backup()
        AtomicFile.writeText(file, text)
    }

    /**
     * 用最近一份备份覆盖当前文件。
     *
     * 只在“读出来发现已损坏”时调用：坏文件留着不如回到上一个能用的版本，图层配置没有别的来源。
     * 与 [apply] 共用一把锁，避免与正在进行中的写回互相覆盖。
     */
    fun restoreLatestBackup(): Boolean = synchronized(writeLock) {
        val latest = backupFiles().lastOrNull() ?: return false
        return try {
            AtomicFile.writeText(file, latest.readText(Charsets.UTF_8))
            Timber.i("layers.json 已从备份恢复：%s", latest.name)
            true
        } catch (e: Exception) {
            Timber.w(e, "layers.json 备份恢复失败：%s", latest.name)
            false
        }
    }

    private fun backup() {
        if (!file.isFile) {
            return
        }
        val stamp = LocalDateTime.now().format(BACKUP_STAMP)
        var target = File(file.parentFile, "${file.name}$BACKUP_PREFIX$stamp")
        // 同一毫秒内连写两次（拖拽松手、开关连点）会撞名：撞了就往后再排一个
        var index = 1
        while (target.exists()) {
            target = File(file.parentFile, "${file.name}$BACKUP_PREFIX$stamp-$index")
            index += 1
        }
        try {
            file.copyTo(target, overwrite = false)
        } catch (e: Exception) {
            // 备份失败不阻断写回：宁可能写下去，也不要因为备份这一步把用户的改动整个卡住
            Timber.w(e, "layers.json 备份失败：%s", target.name)
            return
        }
        prune()
    }

    private fun prune() {
        val all = backupFiles()
        if (all.size <= keepBackups) {
            return
        }
        all.dropLast(keepBackups).forEach { stale ->
            if (!stale.delete()) {
                Timber.w("旧备份未能删除：%s", stale.name)
            }
        }
    }

    /** 按文件名里的时间戳升序，最后一个是最新的。 */
    private fun backupFiles(): List<File> =
        file.parentFile?.listFiles()
            ?.filter { it.name.startsWith(file.name + BACKUP_PREFIX) }
            ?.sortedBy { it.name }
            .orEmpty()

    private companion object {
        const val DEFAULT_BACKUPS = 3
        const val BACKUP_PREFIX = ".bak-"
        val BACKUP_STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")
    }
}


