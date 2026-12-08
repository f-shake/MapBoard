package com.fshake.mapboard.data.location

import android.content.Context
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

/**
 * 这台设备现在能不能用 Google Play 服务的定位。
 *
 * 抽成接口是为了让 `SwitchableLocationSource` 的选择逻辑能在 JVM 单测里跑：
 * 真实判定要碰 `GoogleApiAvailability`（AAR 里的类），测试里换成假实现即可。
 */
interface GmsAvailability {

    fun isAvailable(): Boolean
}

/**
 * 真实判定：只信 `GoogleApiAvailability` 的结论。
 *
 * 不再自己先查 `com.google.android.gms` 包：`GooglePlayServicesUtilLight` 内部已经做过同一次
 * 查询，包缺失时返回的就是 `SERVICE_MISSING`。再查一遍只是多一次 IPC，不会多得到任何信息。
 *
 * 结果按进程缓存：判定发生在每次开始采集时，而装/卸 GMS 本来就要重启应用才谈得上生效。
 */
@Singleton
class GooglePlayServicesAvailability @Inject constructor(
    @ApplicationContext private val context: Context,
) : GmsAvailability {

    private var cached: Boolean? = null

    init {
        // 常量与真实状态码必须相等：不等时 isPlayServicesUsable 会把“可用”误判成不可用。
        // 放在这里而不是单测里，是因为只有这一处能合法引用 ConnectionResult。
        check(PLAY_SERVICES_SUCCESS_CODE == ConnectionResult.SUCCESS) {
            "PLAY_SERVICES_SUCCESS_CODE 与 ConnectionResult.SUCCESS 不一致"
        }
    }

    override fun isAvailable(): Boolean {
        cached?.let { return it }
        val status = runCatching {
            GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        }.getOrDefault(ConnectionResult.SERVICE_MISSING)
        val available = isPlayServicesUsable(status)
        cached = available
        if (!available) {
            Timber.i("Google Play 服务不可用（status=%d），融合定位不可选", status)
        }
        return available
    }
}

/**
 * 纯判定：状态码是 `SUCCESS` 才算可用。
 *
 * [PLAY_SERVICES_SUCCESS_CODE] 用字面量而不是 `ConnectionResult.SUCCESS`，是为了让这段
 * 判定在 JVM 单测里能直接跑（`ConnectionResult` 是 AAR 里的类，测试进程里引用它会连带加载
 * 一堆 Android 类型）。实现里在 init 中比对这个常量，值不一致时会在那一刻炸出来。
 */
internal fun isPlayServicesUsable(statusCode: Int): Boolean =
    statusCode == PLAY_SERVICES_SUCCESS_CODE

/** 与 `ConnectionResult.SUCCESS` 相等；见 [isPlayServicesUsable] 的说明。 */
internal const val PLAY_SERVICES_SUCCESS_CODE = 0
