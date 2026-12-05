package com.fshake.mapboard.ui.map.components

import android.content.Context
import androidx.core.content.edit

/**
 * 记录气泡在屏幕上的位置。
 *
 * 存的是**相对比例**（x / 屏宽、y / 屏高）而不是绝对 dp：换横竖屏、换设备后按比例还原，
 * 气泡不会跑到屏幕外或者压在状态栏上。SharedPreferences 足够——这是一个纯界面偏好，
 * 不值得进 `settings.json` 那套领域设置。
 */
class BubblePositionStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): Pair<Float, Float>? {
        if (!prefs.contains(KEY_X) || !prefs.contains(KEY_Y)) {
            return null
        }
        return prefs.getFloat(KEY_X, 0f) to prefs.getFloat(KEY_Y, 0f)
    }

    fun save(xRatio: Float, yRatio: Float) {
        // 用 KTX 的 edit {}：它保证 apply 一定会被调用，不会漏掉（lint 也盯着这一条）
        prefs.edit {
            putFloat(KEY_X, xRatio.coerceIn(0f, 1f))
            putFloat(KEY_Y, yRatio.coerceIn(0f, 1f))
        }
    }

    private companion object {
        const val PREFS_NAME = "track_bubble"
        const val KEY_X = "x_ratio"
        const val KEY_Y = "y_ratio"
    }
}
