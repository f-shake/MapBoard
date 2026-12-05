package com.fshake.mapboard.domain.model

/**
 * 地图包的来源。
 *
 * 两条入口（系统文件选择器、收件箱里的文件）走同一条导入管线，
 * 差别只在“字节怎么读进来”，所以来源在领域层只是一个标记，不带平台类型。
 */
sealed interface ImportSource {

    /** 系统文件选择器给的 content uri；[displayName] 用来推工程名。 */
    data class Picked(val uri: String, val displayName: String?) : ImportSource

    /** 收件箱（`files/inbox`）里的文件名，不含路径。 */
    data class Inbox(val fileName: String) : ImportSource
}
