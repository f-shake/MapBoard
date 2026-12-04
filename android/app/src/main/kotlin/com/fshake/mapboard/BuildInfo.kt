package com.fshake.mapboard

/**
 * 构建信息快照。
 *
 * 由 Hilt 用 BuildConfig 构造后注入，界面与 ViewModel 只读这里，
 * 这样 ViewModel 在纯 JVM 单测里不需要碰 Android 的 BuildConfig。
 */
data class BuildInfo(
    val versionName: String,
    val versionCode: Int,
    val applicationId: String,
    val buildType: String,
    val isDebug: Boolean,
) {
    /** 形如 2026.12.5（20261205）。 */
    val versionLabel: String get() = "$versionName（$versionCode）"
}
