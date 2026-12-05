package com.fshake.mapboard.domain.model

/** 收件箱里一个文件的类型：只有地图包能直接导入。 */
enum class InboxFileKind { PACKAGE, OTHER }

/**
 * 收件箱（FTP 根目录）里的一个文件。
 *
 * 时间用 epoch 毫秒：格式化交给界面，领域层不碰时区与语言。
 */
data class InboxFile(
    val name: String,
    val sizeBytes: Long,
    val modifiedAtMillis: Long,
    val kind: InboxFileKind,
) {
    val isPackage: Boolean get() = kind == InboxFileKind.PACKAGE
}
