package com.fshake.mapboard.navigation

import android.content.Context
import android.content.Intent

/**
 * 地图探针入口。
 *
 * 探针由 debug 源集用独立 Activity 承载（com.fshake.mapboard.spike.MapSpikeActivity），
 * 所以这里按组件名启动，不引用 debug 源集的任何类型；release 包不含该 Activity，
 * 入口本身也只在 `BuildConfig.DEBUG` 时提供给界面。
 */
internal object DebugSpikeEntry {
    private const val SPIKE_ACTIVITY = "com.fshake.mapboard.spike.MapSpikeActivity"

    /** 启动探针；失败返回 false（例如 debug 源集还没编译进这个包）。 */
    fun open(context: Context): Boolean = runCatching {
        context.startActivity(Intent().setClassName(context, SPIKE_ACTIVITY))
    }.isSuccess
}
