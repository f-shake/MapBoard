package com.fshake.mapboard.domain.track

/**
 * 该注册哪些定位 provider。
 *
 * D91 的教训：只挑一个“首选”provider 会出事——小米平板上 fused 能注册成功却永远
 * 不回调，于是轨迹一个点都没有。所以这里的口径是“能用的全注册”，让系统自己把点
 * 送进来，谁先回调谁算；只有“一个都没有”和“有但全被关掉”才分别报错。
 *
 * 纯函数便于单测：Android 侧只需要把 `LocationManager` 的查询结果喂进来。
 */
object ProviderPlan {

    /** 优先级只影响界面上的说明文字，不影响注册顺序：全都要注册。 */
    val PREFERRED: List<String> = listOf("fused", "gps", "network")

    /** 只看我们认识的三路，忽略 `passive`（它只在别的应用定位时顺带回调，不能当数据源）。 */
    fun plan(available: Set<String>, enabled: (String) -> Boolean): ProviderPlanResult {
        // 认识的排前面，其余（厂商自建 provider、测试注入 provider）排在后面一起注册：
        // 只认三个名字会让“系统里有 provider 但没有一个是我们认识的”变成永远没有点。
        val known = PREFERRED.filter { it in available }
        val others = available.filter { it !in PREFERRED && it != PASSIVE }.sorted()
        val present = known + others
        if (present.isEmpty()) return ProviderPlanResult.NoProvider
        if (present.none(enabled)) return ProviderPlanResult.AllDisabled
        return ProviderPlanResult.Register(present)
    }

    /** 被动 provider 只在别人定位时才有回调，注册它等于挂一个永不触发的监听。 */
    private const val PASSIVE = "passive"
}

sealed interface ProviderPlanResult {

    /** 要注册的 provider（按优先级排序，但**全部**都要注册）。 */
    data class Register(val providers: List<String>) : ProviderPlanResult

    /** 有 provider 但都被用户关掉了：提示去打开定位。 */
    data object AllDisabled : ProviderPlanResult

    /** 一个 provider 都没有：设备/系统不支持，功能不可用。 */
    data object NoProvider : ProviderPlanResult
}
