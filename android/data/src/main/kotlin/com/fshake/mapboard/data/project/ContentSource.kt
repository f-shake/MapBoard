package com.fshake.mapboard.data.project

import java.io.InputStream

/**
 * 把 SAF 的 content uri 打开成流。
 *
 * 抽成接口是为了让 [LocalProjectRepository] 能在 JVM 单测里用本地文件冒充 uri，
 * 而不必把 ContentResolver 拖进单测。
 */
fun interface ContentSource {
    /** 打不开返回 null（文件被删、权限被撤）。 */
    fun open(uri: String): InputStream?
}
