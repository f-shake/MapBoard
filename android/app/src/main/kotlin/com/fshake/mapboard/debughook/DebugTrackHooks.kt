package com.fshake.mapboard.debughook

import android.content.Context
import com.fshake.mapboard.BuildConfig
import timber.log.Timber

/**
 * 调试钩子的入口：主代码（main 源集）与 debug 专属实现之间的唯一桥。
 *
 * 为什么用反射而不是静态引用：注入器整份文件在 `src/debug`，main 编译时根本看不到那个类；
 * 直接引用会让 release 变体编译失败。反射只在 debug 包里发生一次（类查找），
 * release 里 `clazz` 恒为 null，退化成空操作。
 *
 * 包名不叫 `debug`：仓库根的 `.gitignore` 有 `[Dd]ebug/`，那个名字的目录会被静默忽略，
 * 提交后干净检出就编不过（`android/.gitignore` 只给 app 的 debug 源集开了豁免）。
 */
object DebugTrackHooks {

    private const val INJECTOR_CLASS = "com.fshake.mapboard.debug.SimulatedTrackInjectorKt"

    private val clazz: Class<*>? = if (BuildConfig.DEBUG) {
        runCatching { Class.forName(INJECTOR_CLASS) }
            .onFailure { Timber.w(it, "调试注入器不可用（debug 源集未编译）") }
            .getOrNull()
    } else {
        null
    }

    /** 启动时调用：有开关文件才真的开始注入。返回是否已拉起。 */
    fun startIfRequested(context: Context): Boolean {
        val target = clazz ?: return false
        return runCatching {
            target.getMethod("startSimulatedTrackIfRequested", Context::class.java)
                .invoke(null, context) as? Boolean ?: false
        }.getOrDefault(false)
    }

    /** 启动时调用：清掉上次强杀留下的模拟 provider，避免它饿死真实定位。 */
    fun removeLeftoverProvider(context: Context) {
        val target = clazz ?: return
        runCatching {
            target.getMethod("removeLeftoverSimulatedProvider", Context::class.java)
                .invoke(null, context)
        }.onFailure { Timber.w(it, "清理残留模拟 provider 失败") }
    }
}
