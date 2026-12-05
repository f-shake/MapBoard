package com.fshake.mapboard.data.util

import java.io.File

/**
 * 收件箱文件名的唯一校验口径。
 *
 * 收件箱里的文件全部来自匿名 FTP，是外部输入；而“界面传来的字符串”与“磁盘上真实存在的
 * 文件名”必须过同一道门，否则会出现“列得出来、删不掉、导不进”的怪状态。
 * 删除（[com.fshake.mapboard.data.inbox.InboxRepositoryImpl]）与导入
 * （[com.fshake.mapboard.data.project.LocalProjectRepository]）都调这里，不再各写一份。
 *
 * 两条判定原则：
 * 1. 只按“整名”判点：`.` 与 `..` 必须拒，但 `a..b.mbmpkg` 是完全合法的 Windows/macOS
 *    文件名（FTP 客户端真能传上来），不能因为含 `..` 就拒——早先那份实现就是这么写的，
 *    结果这类文件列得出来却永远删不掉、也导不进。
 * 2. 路径分隔符与控制字符必须拒：这是真正能逃出 `files/inbox` 的东西。
 */
object InboxNames {

    /** 只接受收件箱里的直接文件名（不含任何路径成分）。 */
    fun isSafe(name: String): Boolean =
        name.isNotEmpty() &&
            name != "." &&
            name != ".." &&
            !name.contains('/') &&
            !name.contains('\\') &&
            name.none { it.isISOControl() }

    /**
     * 合法且确实存在的收件箱文件；名字不合法或文件不在都返回 null。
     *
     * 两者合成一个返回值是刻意的：对用户来说“名字不对”和“文件没了”是同一件事
     * （点导入/删除时那个文件已经不可达），没必要分两种文案。
     */
    fun existingFile(inbox: File, name: String): File? =
        if (!isSafe(name)) null else File(inbox, name).takeIf { it.isFile }
}
