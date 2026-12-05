package com.fshake.mapboard.data.util

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * 小文件原子写：先写临时文件、fsync，再改名覆盖。
 *
 * 偏好与设置都靠它保证“写到一半被杀”不会留下半个 JSON——
 * 半个 JSON 会被读端当成损坏，等于把用户设置清零。
 *
 * 两道保护缺一不可：
 * 1. **临时文件名带随机后缀**：两个 writer 各写各的临时文件，不会互相截断。
 *    以前临时名固定为 `<name>.tmp`，两次快速切开关就会交错写、甚至让后一个 writer
 *    把前一个刚改名成功的文件删掉（那条“先删再改名”的回退分支恰好会这么做）。
 * 2. **按目标路径加锁**：同一文件的写串行化，最后落盘的一定是最后一次写的内容。
 */
object AtomicFile {

    /** 目标绝对路径 → 锁对象。文件数量很少（settings.json、偏好文件），不需要回收。 */
    private val locks = ConcurrentHashMap<String, Any>()

    fun writeText(file: File, text: String) {
        writeBytes(file, text.toByteArray(Charsets.UTF_8))
    }

    fun writeBytes(file: File, bytes: ByteArray) {
        val parent = file.parentFile ?: throw IOException("找不到目录：${file.absolutePath}")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("无法创建目录：${parent.absolutePath}")
        }
        val lock = locks.computeIfAbsent(file.absolutePath) { Any() }
        synchronized(lock) {
            val tmp = File(parent, file.name + ".tmp-" + System.nanoTime())
            try {
                FileOutputStream(tmp).use { out ->
                    out.write(bytes)
                    out.flush()
                    out.fd.sync()
                }
                if (!tmp.renameTo(file)) {
                    // Windows 上 renameTo 不能覆盖已存在文件；先删再改名
                    if (file.exists() && !file.delete()) {
                        throw IOException("无法覆盖：${file.absolutePath}")
                    }
                    if (!tmp.renameTo(file)) {
                        throw IOException("无法写入：${file.absolutePath}")
                    }
                }
            } finally {
                if (tmp.exists()) {
                    tmp.delete()
                }
            }
        }
    }
}
