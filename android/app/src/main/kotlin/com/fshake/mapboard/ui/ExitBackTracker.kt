package com.fshake.mapboard.ui

/**
 * 双击返回退出的计时器。
 *
 * 与 MAUI 版一致：第一次按返回只提示“再按一次退出应用”，[windowMillis] 内再按一次
 * 才真正退出。抽成纯函数是为了让“2 秒窗口”能在 JVM 单测里验证，而不是靠手测。
 *
 * 不线程安全：只在主线程的返回回调里用。
 */
class ExitBackTracker(
    private val windowMillis: Long = DEFAULT_WINDOW_MILLIS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private var lastPressMillis: Long? = null

    /** 返回 true 表示这次按键应当退出；false 表示只应提示一次。 */
    fun onBackPressed(): Boolean {
        val last = lastPressMillis
        val current = now()
        return if (last != null && current - last <= windowMillis) {
            lastPressMillis = null
            true
        } else {
            lastPressMillis = current
            false
        }
    }

    private companion object {
        /** 与 MAUI 版的两秒一致；再短会误判“手快连按”，再长会让用户以为没反应。 */
        const val DEFAULT_WINDOW_MILLIS = 2_000L
    }
}
