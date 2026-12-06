package com.fshake.mapboard.data.location

/**
 * 调试注入用的 provider 名字。
 *
 * 注入器本身是 debug 专属（放在 `:app` 的 `src/debug`），但采点策略（`:data` 的主代码）需要
 * 知道这个名字：这个 provider 的采样优先级最高，残留时会饿死真实定位。所以名字留在主代码里，
 * 两边引用同一个常量，改名只改一处。
 */
object TrackDebugProvider {
    const val SIMULATED: String = "mapboard_debug"
}
