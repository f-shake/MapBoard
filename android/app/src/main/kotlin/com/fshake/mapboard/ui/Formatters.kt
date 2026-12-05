package com.fshake.mapboard.ui

import java.util.Locale

/**
 * 字节数的人类可读形式：1023 B / 1.0 KiB / 103.0 MiB / 1.2 GiB（1024 进制，一位小数）。
 *
 * 用 1024 进制而不是 1000：这些数字来自文件系统与 zip 包，和系统“文件大小”里的数字
 * 保持一致，用户才不会觉得对不上。固定 [Locale.US]：小数点不能跟着系统语言变成逗号，
 * 否则“1,2 MiB”会被当成 1.2 MiB 与 1 与 2 三种意思。
 */
fun formatBytes(bytes: Long): String = when {
    bytes < KIB -> "$bytes B"
    bytes < MIB -> formatUnit(bytes, KIB, "KiB")
    bytes < GIB -> formatUnit(bytes, MIB, "MiB")
    else -> formatUnit(bytes, GIB, "GiB")
}

private const val KIB = 1024L
private const val MIB = KIB * 1024L
private const val GIB = MIB * 1024L

private fun formatUnit(bytes: Long, unit: Long, suffix: String): String =
    String.format(Locale.US, "%.1f %s", bytes.toDouble() / unit, suffix)
