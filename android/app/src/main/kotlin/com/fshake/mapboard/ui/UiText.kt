package com.fshake.mapboard.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import android.content.Context

/**
 * 一条待显示的文案。
 *
 * ViewModel 不认识 `Context`，但所有面向用户的文案又必须集中在 `strings.xml`，
 * 所以 ViewModel 只描述“要显示哪一条 + 参数”，真正取字符串在 Compose 侧做。
 *
 * [Literal] 只用于已经由领域层给好文案的场景（`ProjectError.userMessage()`），
 * 新写的界面文案一律用 [Res]。
 */
sealed interface UiText {

    data class Res(@StringRes val id: Int, val args: List<Any> = emptyList()) : UiText

    data class Literal(val value: String) : UiText
}

@Composable
fun UiText.resolve(): String = when (this) {
    is UiText.Res -> if (args.isEmpty()) {
        stringResource(id)
    } else {
        stringResource(id, *args.toTypedArray())
    }

    is UiText.Literal -> value
}

/**
 * 非 Compose 环境（通知、Service）用的取文案：与 [resolve] 同一个口径。
 *
 * 通知栏里也要显示里程与单位，而它拿不到 `stringResource`；把这一份口径放在这里，
 * 通知就不用再自己拼一遍“m / km”。
 */
fun UiText.resolve(context: Context): String = when (this) {
    is UiText.Res -> context.getString(id, *args.toTypedArray())
    is UiText.Literal -> value
}
