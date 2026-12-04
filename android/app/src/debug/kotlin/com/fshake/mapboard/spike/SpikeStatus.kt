package com.fshake.mapboard.spike

/**
 * 地图探针状态区的一行。
 *
 * 用一个通用行模型而不是 7 个散字段，是为了让“失败行红字”只由数据决定，
 * 界面层不需要知道每一行的含义。
 */
data class StatusLine(
    val label: String,
    val value: String,
    val isError: Boolean = false,
)

/**
 * 地图探针的界面状态（仅供调试，不参与任何业务）。
 *
 * 7 行固定顺序与 A1 计划 §6.5 一致；[hints] 只在探针数据未就位时出现，
 * 用来显示 adb 推送命令。
 */
data class SpikeStatus(
    // 由 :app 的 buildConfigField ESRI_VERSION 注入（版本目录单源），不在源码里写死
    val sdkVersion: String = com.fshake.mapboard.BuildConfig.ESRI_VERSION,
    val databaseLine: String = "未检查",
    val databaseIsError: Boolean = false,
    val tableLine: String = "—",
    val tableIsError: Boolean = false,
    val layerLine: String = "—",
    val layerIsError: Boolean = false,
    val scaleLine: String = "—",
    val scaleIsError: Boolean = false,
    val identifyLine: String = "点击地图做一次 identify",
    val identifyIsError: Boolean = false,
    val timingLine: String = "—",
    val canZoom: Boolean = false,
    val hints: List<String> = emptyList(),
) {
    /** 状态区固定 7 行。 */
    val lines: List<StatusLine>
        get() = listOf(
            StatusLine("SDK 版本", sdkVersion),
            StatusLine("库文件", databaseLine, databaseIsError),
            StatusLine("表数量", tableLine, tableIsError),
            StatusLine("已加载图层", layerLine, layerIsError),
            StatusLine("当前比例尺", scaleLine, scaleIsError),
            StatusLine("identify 结果", identifyLine, identifyIsError),
            StatusLine("最近操作耗时", timingLine),
        )
}
