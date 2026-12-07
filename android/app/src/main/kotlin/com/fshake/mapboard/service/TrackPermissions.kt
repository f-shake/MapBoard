package com.fshake.mapboard.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import timber.log.Timber

/**
 * 轨迹功能涉及的权限与系统开关判断。
 *
 * 与 [FtpPermissions] 的差别：FTP 没有通知也能照常工作，权限被拒只是少一个停止按钮；
 * 轨迹没有“精确位置”就记录不了（只有大致位置时误差可达公里级，画出来的线没有意义），
 * 所以这里既回答“给没给”，也负责把用户送去能改这个开关的地方。
 *
 * 为什么“精确位置”和“大致位置”要分开看：Android 12 起用户可以只授予“大致位置”
 * （COARSE），此时 `ACCESS_FINE_LOCATION` 的检查结果是拒绝、而 COARSE 是允许的。
 * 只看 FINE 会把这种情况报成“没权限”，用户去权限列表里找不到“未授权”的项。本类不单独
 * 判 COARSE——记录要的就是 FINE，判据只用 [hasFineLocation]，提示文案里说清“改成精确”。
 *
 * “定位总开关关了吗”不在这里判：`LocationManager` 的 provider 状态由 `TrackRepository`
 * 开记录时通过 `LocationSource.availability()` 统一回答，免得同一个判断在两处各写一遍。
 */
object TrackPermissions {

    /** 有“精确位置”吗。轨迹记录必须为真，否则按 §7 E1 提示用户去改。 */
    fun hasFineLocation(context: Context): Boolean =
        isGranted(context, Manifest.permission.ACCESS_FINE_LOCATION)

    /**
     * 有“始终允许”（后台定位）吗。
     *
     * Android 10 以下没有这个权限，后台定位本来就不受“仅在使用时”限制，算“有”。
     * 与 [hasFineLocation] 一样只回答状态，怎么引导用户去改由界面决定。
     */
    fun hasBackgroundLocation(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            isGranted(context, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    /**
     * 当前的后台定位档位：决定要不要在记录开始时提醒一句。
     *
     * 为什么不直接用 [hasBackgroundLocation]：Android 10 以下那一档是“系统没有这个开关”，
     * 与“有开关但用户选了仅在使用时”是两件事——前者不该弹任何提示。
     */
    fun backgroundState(context: Context): BackgroundLocationState =
        backgroundLocationState(Build.VERSION.SDK_INT, hasBackgroundLocation(context))

    /**
     * 需要请求通知权限吗：Android 13 起才有这个运行时权限，低版本装好即有。
     *
     * 实现放在 [NotificationPermission]：FTP 侧要用同一份判断，不能在这里再写一遍。
     */
    fun needsNotification(context: Context): Boolean = NotificationPermission.needed(context)

    /** 打开系统的“位置信息”设置页，用户在这里能打开定位总开关。 */
    fun openLocationSettings(context: Context) {
        startSettings(
            context,
            Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            "打开定位设置失败",
        )
    }

    /**
     * 打开本应用的系统设置页（权限列表在这里）。
     *
     * Android 12 起没有“精确/大致位置”的单独开关页，用户只能在应用详情里改权限，
     * 所以 §7 E1 的“去设置”落到这里而不是定位总开关。
     */
    fun openAppSettings(context: Context) {
        startSettings(
            context,
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                "package:${context.packageName}".toUri(),
            ),
            "打开应用设置失败",
        )
    }

    private fun isGranted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /**
     * 拉起设置页。
     *
     * 必须带 `FLAG_ACTIVITY_NEW_TASK`：这里拿到的往往是 Application context（服务与 ViewModel
     * 都只该持它），而系统设置是另一个应用的 Activity，非 Activity context 起 Activity 会被拒绝。
     * 设置页缺失（极少见：被裁过的系统镜像）时只记日志，不能让点一下按钮就崩。
     */
    private fun startSettings(context: Context, intent: Intent, failureMessage: String) {
        runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { Timber.w(it, failureMessage) }
    }
}

/**
 * 后台定位的档位。
 *
 * 为什么单独一个枚举而不是两个 Boolean：界面要显示“始终允许 / 仅在使用时”，
 * 而 Android 10 以下连这一项都没有，得能区分“系统没有这个开关”与“有开关但选了仅在使用时”。
 */
enum class BackgroundLocationState {
    /** 系统里没有“始终允许”这一档（Android 10 以下）：不需要引导。 */
    UNSUPPORTED,

    /** “始终允许”：锁屏后系统仍然允许取定位。 */
    ALWAYS,

    /** “仅在使用时”：锁屏后部分 ROM（小米实测）会把定位注册整组摘掉，轨迹会断。 */
    WHILE_IN_USE,
}

/**
 * 把“系统版本 + 后台权限是否授予”映射成档位。
 *
 * 抽成纯函数是为了让 JVM 单测能直接断言三个分支——权限本身要 Context，那部分只能靠设备测。
 */
fun backgroundLocationState(sdkInt: Int, backgroundGranted: Boolean): BackgroundLocationState = when {
    sdkInt < Build.VERSION_CODES.Q -> BackgroundLocationState.UNSUPPORTED
    backgroundGranted -> BackgroundLocationState.ALWAYS
    else -> BackgroundLocationState.WHILE_IN_USE
}
