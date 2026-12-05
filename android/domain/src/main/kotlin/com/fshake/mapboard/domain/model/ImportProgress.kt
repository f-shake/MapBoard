package com.fshake.mapboard.domain.model

/**
 * 导入地图包所处的阶段。
 *
 * 枚举顺序就是进度推进的顺序，界面按它换文案，不自己猜“现在在干嘛”。
 *
 * 复制排在最前不是随意排的：两条入口（SAF 的 content uri、收件箱里的文件）都得先把字节
 * 落成一份可随机读的真文件，zip 才校验得动，所以“先复制、再检查”。
 *
 * [hasByteProgress] 区分“这一段有字节口径”与“只是阶段名”：校验、解码、替换、回读
 * 都拿不出独立的进度，界面在这些阶段该画不确定进度条，而不是把上一段的百分比接着用。
 */
enum class ImportStage(val hasByteProgress: Boolean) {

    /** 把源文件搬进导入临时目录（SAF 的 uri 与收件箱里的文件都要走这一步）。 */
    COPYING(hasByteProgress = true),

    /** 校验 zip 结构与条目安全性。 */
    INSPECTING(hasByteProgress = false),

    /** 解包两个根级条目（`layers.json` 与 `layers.geodatabase`）。 */
    EXTRACTING(hasByteProgress = true),

    /** 解码 `layers.json`。 */
    DECODING(hasByteProgress = false),

    /** 原子替换工程目录（旧工程先改名成回滚点）。 */
    REPLACING(hasByteProgress = false),

    /** 回读新工程；读不出来要回滚。 */
    LOADING(hasByteProgress = false),
}

/**
 * 一次导入的进度。
 *
 * [totalBytes] 为 0 表示总量未知：SAF 给的 content uri 常常查不到大小，
 * 此时界面退化成不确定进度条，而不是假装 0%。
 */
data class ImportProgress(
    val stage: ImportStage,
    val doneBytes: Long = 0,
    val totalBytes: Long = 0,
) {
    /** 0..1 的完成比例；null 表示不确定。 */
    val fraction: Float?
        get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
}
