package com.fshake.mapboard.ui.track

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.SpeedScale
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.track.ProfileAxis
import com.fshake.mapboard.domain.track.ProfileSample
import com.fshake.mapboard.domain.track.TrackPalette
import com.fshake.mapboard.domain.track.TrackProfile
import com.fshake.mapboard.ui.UNKNOWN_VALUE
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.trackDistanceText
import com.fshake.mapboard.ui.trackDurationText
import com.fshake.mapboard.ui.trackSpeedText
import java.util.Locale

/**
 * 轨迹剖面图：上面速度、下面海拔，共用一条横轴与一个游标。
 *
 * 只用 `Canvas` 自己画：项目里没有图表库，而这里最要紧的一件事——折线按速度着色、
 * 与地图上那条线同一套色带——恰恰是所有现成库都不原生支持的东西。轴、网格与游标
 * 加起来也就这一屏代码，换库反而要在别人的抽象上再糊一层。
 *
 * 高度由宿主约束（详情页整页可滚），这里不自己滚：两栏布局下它和图一起被放进右列。
 */
@Composable
fun TrackChartPanel(
    state: TrackUiState,
    onAxis: (ProfileAxis) -> Unit,
    onCursor: (Float?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val profile = state.chartProfile
    val chart = state.chart
    Column(modifier = modifier.fillMaxWidth()) {
        if (chart == null || profile == null) {
            // 详情页里唯一的可能是“点表读失败、算不出剖面”，不是“还没选轨迹”——页面是按
            // id 打开的，没有可选的余地。所以文案就说“没有可画的曲线”，不指向列表。
            Text(
                text = stringResource(R.string.track_chart_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = MbSpacing.md),
            )
            return@Column
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = MbSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(modifier = Modifier.weight(1f))
            SegmentedChoice(
                labels = listOf(
                    stringResource(R.string.track_chart_axis_distance),
                    stringResource(R.string.track_chart_axis_time),
                ),
                selectedIndex = if (chart.axis == ProfileAxis.DISTANCE) 0 else 1,
                onSelect = { index -> onAxis(if (index == 0) ProfileAxis.DISTANCE else ProfileAxis.TIME) },
            )
        }

        val cursorSample = chart.cursorFraction?.let { fraction ->
            profile.samples[ChartMath.sampleIndexAtFraction(fraction, profile.samples, chart.axis, ChartMath.axisTicks(profile.samples, chart.axis))]
        }
        CursorReadout(
            sample = cursorSample,
            speedUnit = state.speedUnit,
            modifier = Modifier.padding(top = MbSpacing.sm),
        )

        SpeedLegend(scale = profile.speedScale, speedUnit = state.speedUnit)

        // 速度与海拔上下同时画（用户 2026-12-07 要求）：换页看曲线等于让人记着上一张的形状
        ProfileChart(
            profile = profile,
            tab = ChartTab.SPEED,
            axis = chart.axis,
            speedUnit = state.speedUnit,
            cursorFraction = chart.cursorFraction,
            cursorSample = cursorSample,
            onCursor = onCursor,
            modifier = Modifier.padding(top = MbSpacing.sm),
        )
        ProfileChart(
            profile = profile,
            tab = ChartTab.ALTITUDE,
            axis = chart.axis,
            speedUnit = state.speedUnit,
            cursorFraction = chart.cursorFraction,
            cursorSample = cursorSample,
            onCursor = onCursor,
            modifier = Modifier.padding(top = MbSpacing.md),
        )
    }
}
/**
 * 游标读数。
 *
 * 用真的 Text 而不是把数字画进 Canvas：画进去读屏软件读不到，而且深色主题下还得自己
 * 算对比度。
 */
@Composable
private fun CursorReadout(
    sample: ProfileSample?,
    speedUnit: SpeedUnit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier.fillMaxWidth()) {
        ReadoutCell(
            label = stringResource(R.string.track_chart_cursor_distance),
            value = sample?.let { trackDistanceText(it.distanceMeters).resolve() } ?: UNKNOWN_VALUE,
            modifier = Modifier.weight(1f),
        )
        ReadoutCell(
            label = stringResource(R.string.track_chart_cursor_speed),
            value = sample?.let { trackSpeedText(it.speedMps, speedUnit).resolve() } ?: UNKNOWN_VALUE,
            modifier = Modifier.weight(1f),
        )
        ReadoutCell(
            label = stringResource(R.string.track_chart_cursor_altitude),
            value = sample?.altitudeMeters?.let { metersText(it) } ?: UNKNOWN_VALUE,
            modifier = Modifier.weight(1f),
        )
        ReadoutCell(
            label = stringResource(R.string.track_chart_cursor_time),
            value = sample?.let { trackDurationText(it.elapsedMillis) } ?: UNKNOWN_VALUE,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ReadoutCell(label: String, value: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleSmall)
    }
}

/** 速度色带图例：没有它，“红=快、蓝=慢”只能靠猜（用户 2026-12-07 指出）。 */
@Composable
private fun SpeedLegend(scale: com.fshake.mapboard.domain.model.SpeedScale?, speedUnit: SpeedUnit) {
    if (scale == null) {
        return
    }
    val colors = androidx.compose.runtime.remember(scale) {
        com.fshake.mapboard.domain.track.TrackColorScale().legendColors(8)
    }
    Column(modifier = Modifier.fillMaxWidth().padding(top = MbSpacing.xs)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(R.string.track_chart_legend_title),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.width(MbSpacing.sm))
            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .background(Brush.horizontalGradient(colors.map { Color(it) })),
            )
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(speedText(scale.minKmh, speedUnit), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.weight(1f))
            Text(speedText((scale.minKmh + scale.maxKmh) / 2, speedUnit), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(modifier = Modifier.weight(1f))
            Text(speedText(scale.maxKmh, speedUnit), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun speedText(kmh: Double, unit: SpeedUnit): String =
    com.fshake.mapboard.ui.trackSpeedText(kmh / 3.6, unit).resolve()

/** 一条线的图例：一小段实线 + 名称。 */
@Composable
private fun LineLegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier
                .width(14.dp)
                .height(2.dp)
                .background(color),
        )
        Spacer(modifier = Modifier.width(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** 两选一的分段控件：与抽屉里其它控件同一套表面色与圆角，不用实验期的 Chip。 */
@Composable
private fun SegmentedChoice(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(
                        if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                    )
                    .clickable { onSelect(index) }
                    .padding(horizontal = MbSpacing.md, vertical = 4.dp),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/** 绘图区域的内边距：左边留给纵轴标签，下边留给横轴标签，其余是一圈呼吸位。 */
private data class ChartInsets(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
)

/** 曲线上的一颗点，已经换算成显示单位与颜色。 */
private data class PlotPoint(
    val x: Double,
    val y: Double,
    val breakBefore: Boolean,
    val colorArgb: Int?,
)

/** 一次绘图所需的全部数值：刻度、两条曲线、单位。 */
private class ChartRender(
    val xTicks: ChartTicks,
    val yTicks: ChartTicks,
    val main: List<PlotPoint>,
    val secondary: List<PlotPoint>,
)

@Composable
private fun ProfileChart(
    profile: TrackProfile,
    tab: ChartTab,
    axis: ProfileAxis,
    speedUnit: SpeedUnit,
    cursorFraction: Float?,
    cursorSample: ProfileSample?,
    onCursor: (Float?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val render = remember(profile, tab, axis, speedUnit) {
        buildRender(profile, tab, axis, speedUnit)
    }
    val emptyRes = if (tab == ChartTab.SPEED) {
        R.string.track_chart_no_speed
    } else {
        R.string.track_chart_no_altitude
    }
    if (render == null) {
        Text(
            text = stringResource(emptyRes),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = modifier.padding(vertical = MbSpacing.md),
        )
        return
    }

    val textMeasurer = rememberTextMeasurer()
    val labelStyle = TextStyle(
        fontSize = 10.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    val yLabels = remember(render, tab, speedUnit, axis) {
        render.yTicks.ticks.map { formatYAxis(it, tab, speedUnit) }
    }
    val xLabels = remember(render, axis) {
        render.xTicks.ticks.map { formatXAxis(it, axis) }
    }
    val yLayouts = remember(yLabels, labelStyle) { yLabels.map { textMeasurer.measure(it, labelStyle) } }
    val xLayouts = remember(xLabels, labelStyle) { xLabels.map { textMeasurer.measure(it, labelStyle) } }
    val yLabelWidth = remember(yLayouts) { yLayouts.maxOfOrNull { it.size.width } ?: 0 }

    val density = LocalDensity.current
    val gapPx = with(density) { 6.dp.toPx() }
    val topPx = with(density) { 6.dp.toPx() }
    val bottomPx = with(density) { (xLayouts.maxOfOrNull { it.size.height } ?: 0) + gapPx }
    val insets = ChartInsets(
        left = yLabelWidth + gapPx,
        right = gapPx,
        top = topPx,
        bottom = bottomPx,
    )

    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val textColor = MaterialTheme.colorScheme.onSurfaceVariant
    val curveColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.tertiary
    val cursorColor = MaterialTheme.colorScheme.onSurface

    var size by remember { mutableStateOf(IntSize.Zero) }
    val currentCursor by rememberUpdatedState(onCursor)
    // 读屏要听的是“这张图画了什么”，逐点读数由上面的四格文字负责
    val description = stringResource(
        R.string.track_chart_description,
        stringResource(if (tab == ChartTab.SPEED) R.string.track_chart_tab_speed else R.string.track_chart_tab_altitude),
        profile.sourcePointCount,
    )

    Column(modifier = modifier.fillMaxWidth()) {
        // 标题行：左边是纵轴单位，右边是“线的图例”——海拔图上那条淡色线是什么，
        // 不写清楚就只能靠猜（用户 2026-12-07 指出）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(yAxisTitle(tab, speedUnit)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.weight(1f))
            if (tab == ChartTab.ALTITUDE) {
                LineLegendItem(curveColor, stringResource(R.string.track_chart_line_gps))
                if (profile.hasPressure) {
                    Spacer(modifier = Modifier.width(MbSpacing.md))
                    LineLegendItem(secondaryColor, stringResource(R.string.track_chart_line_pressure))
                }
            }
        }
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(200.dp)
                .onSizeChanged { size = it }
                .semantics { contentDescription = description }
                .pointerInput(render, insets, size) {
                    detectTapGestures(
                        onTap = { offset -> currentCursor(fractionAt(offset.x, insets, size.width)) },
                        // 双击清掉游标（用户 2026-12-07 要求）：读数回到占位符，地图上的圆点也收掉
                        onDoubleTap = { currentCursor(null) },
                    )
                }
                .pointerInput(render, insets, size) {
                    detectHorizontalDragGestures { change, _ ->
                        currentCursor(fractionAt(change.position.x, insets, size.width))
                    }
                },
        ) {
            val left = insets.left
            val right = size.width - insets.right
            val top = insets.top
            val bottom = size.height - insets.bottom
            if (right <= left || bottom <= top) {
                return@Canvas
            }

            // 网格与刻度
            render.xTicks.ticks.forEach { tick ->
                val x = xPx(tick, render, insets, size)
                drawLine(gridColor, Offset(x, top), Offset(x, bottom), strokeWidth = 1f)
            }
            render.yTicks.ticks.forEach { tick ->
                val y = yPx(tick, render, insets, size)
                drawLine(gridColor, Offset(left, y), Offset(right, y), strokeWidth = 1f)
            }
            yLayouts.forEachIndexed { index, layout ->
                val y = yPx(render.yTicks.ticks[index], render, insets, size)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(left - gapPx - layout.size.width, y - layout.size.height / 2f),
                )
            }
            xLayouts.forEachIndexed { index, layout ->
                val x = xPx(render.xTicks.ticks[index], render, insets, size)
                val clamped = (x - layout.size.width / 2f).coerceIn(0f, size.width - layout.size.width.toFloat())
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(clamped, bottom + gapPx / 2f),
                )
            }

            // 海拔页先铺一层渐变，曲线才有“体量”
            if (tab == ChartTab.ALTITUDE && render.main.isNotEmpty()) {
                val area = areaPath(render.main, render, insets, size, bottom)
                drawPath(
                    path = area,
                    brush = Brush.verticalGradient(
                        colors = listOf(curveColor.copy(alpha = 0.30f), Color.Transparent),
                        startY = top,
                        endY = bottom,
                    ),
                )
            }
            if (render.secondary.isNotEmpty()) {
                drawSeries(render.secondary, secondaryColor, 1.5f, render, insets, size)
            }
            drawSeries(render.main, curveColor, 2f, render, insets, size)

            // 游标
            val fraction = cursorFraction
            if (fraction != null) {
                val x = left + fraction.coerceIn(0f, 1f) * (right - left)
                drawLine(cursorColor, Offset(x, top), Offset(x, bottom), strokeWidth = 2f)
                val cursorValue = cursorSample?.let { sample ->
                    when (tab) {
                        ChartTab.SPEED -> sample.speedMps?.let { displaySpeed(it, speedUnit) }
                        ChartTab.ALTITUDE -> sample.altitudeMeters
                    }
                }
                if (cursorValue != null) {
                    drawCircle(
                        color = cursorColor,
                        radius = 3.dp.toPx(),
                        center = Offset(x, yPx(cursorValue, render, insets, size)),
                    )
                }
                // 竖直线两端各点一下，视觉上像被“夹住”
                drawCircle(cursorColor, 2.dp.toPx(), Offset(x, top))
                drawCircle(cursorColor, 2.dp.toPx(), Offset(x, bottom))
            }
        }
    }
}

/** 把游标位置换算成 0..1；点击落在绘图区之外时钳到两端。 */
private fun fractionAt(x: Float, insets: ChartInsets, width: Int): Float {
    val left = insets.left
    val right = width - insets.right
    if (right <= left) {
        return 0f
    }
    return ((x - left) / (right - left)).coerceIn(0f, 1f)
}

private fun xPx(value: Double, render: ChartRender, insets: ChartInsets, size: IntSize): Float {
    val left = insets.left
    val right = size.width - insets.right
    val span = render.xTicks.span.takeIf { it > 0.0 } ?: 1.0
    return (left + (value - render.xTicks.min) / span * (right - left)).toFloat()
}

private fun yPx(value: Double, render: ChartRender, insets: ChartInsets, size: IntSize): Float {
    val top = insets.top
    val bottom = size.height - insets.bottom
    val span = render.yTicks.span.takeIf { it > 0.0 } ?: 1.0
    return (bottom - (value - render.yTicks.min) / span * (bottom - top)).toFloat()
}

private fun DrawScope.drawSeries(
    points: List<PlotPoint>,
    stroke: Color,
    width: Float,
    render: ChartRender,
    insets: ChartInsets,
    size: IntSize,
) {
    for (index in 1 until points.size) {
        val current = points[index]
        // 断点处不连：跨定位来源的那一跳连起来就是一条凭空出现的直线
        if (current.breakBefore) {
            continue
        }
        val previous = points[index - 1]
        drawLine(
            color = current.colorArgb?.let { Color(it) } ?: stroke,
            start = Offset(
                xPx(previous.x, render, insets, size),
                yPx(previous.y, render, insets, size),
            ),
            end = Offset(
                xPx(current.x, render, insets, size),
                yPx(current.y, render, insets, size),
            ),
            strokeWidth = width,
        )
    }
}

/** 闭合的面积路径；每个分段各闭合一次，断点两侧不会连成一片。 */
private fun areaPath(
    points: List<PlotPoint>,
    render: ChartRender,
    insets: ChartInsets,
    size: IntSize,
    bottom: Float,
): Path {
    val path = Path()
    var lastX = 0f
    var open = false
    points.forEach { point ->
        val x = xPx(point.x, render, insets, size)
        val y = yPx(point.y, render, insets, size)
        if (!open || point.breakBefore) {
            if (open) {
                path.lineTo(lastX, bottom)
                path.close()
            }
            path.moveTo(x, y)
            open = true
        } else {
            path.lineTo(x, y)
        }
        lastX = x
    }
    if (open) {
        path.lineTo(lastX, bottom)
        path.close()
    }
    return path
}

/** 把剖面换算成可绘制的两条曲线。返回 null 表示这一页没有可画的数据。 */
private fun buildRender(
    profile: TrackProfile,
    tab: ChartTab,
    axis: ProfileAxis,
    speedUnit: SpeedUnit,
): ChartRender? {
    val samples = profile.samples
    if (samples.isEmpty()) {
        return null
    }
    val xMax = ChartMath.axisValue(samples.last(), axis)
    val xTicks = if (axis == ProfileAxis.TIME) {
        ChartMath.timeTicks(0L, xMax.toLong().coerceAtLeast(1L), 4)
    } else {
        ChartMath.ticks(0.0, xMax, 4)
    }
    return when (tab) {
        ChartTab.SPEED -> {
            val scale = profile.speedScale
            val points = samples.mapPoints { sample ->
                val mps = sample.speedMps ?: return@mapPoints null
                PlotPoint(
                    x = ChartMath.axisValue(sample, axis),
                    y = displaySpeed(mps, speedUnit),
                    breakBefore = false,
                    colorArgb = speedColor(mps, scale),
                )
            }
            if (points.isEmpty()) {
                null
            } else {
                ChartRender(
                    xTicks = xTicks,
                    yTicks = ChartMath.ticks(0.0, points.maxOf { it.y }, 4),
                    main = points,
                    secondary = emptyList(),
                )
            }
        }

        ChartTab.ALTITUDE -> {
            // 气压高差要锚到 GPS 海拔的基准上，两条线才在同一根纵轴上
            val reference = samples.firstNotNullOfOrNull { it.altitudeMeters }
            val main = samples.mapPoints { sample ->
                val altitude = sample.altitudeMeters ?: return@mapPoints null
                PlotPoint(ChartMath.axisValue(sample, axis), altitude, false, null)
            }
            val secondary = samples.mapPoints { sample ->
                val converted = ChartMath.barometricAltitude(reference, sample.pressureRelativeMeters)
                    ?: return@mapPoints null
                PlotPoint(ChartMath.axisValue(sample, axis), converted, false, null)
            }
            val values = (main + secondary).map { it.y }
            if (values.isEmpty()) {
                null
            } else {
                ChartRender(
                    xTicks = xTicks,
                    yTicks = ChartMath.ticks(values.min(), values.max(), 4),
                    main = main,
                    secondary = secondary,
                )
            }
        }
    }
}

/**
 * 丢掉没有可信值的样本，但**断点不能跟着丢**。
 *
 * 分段起点那颗常常同时是“没有速度读数”的那颗（记录器把段首标成 `skipDistance`，芯片又不报
 * 速度时 `smoothedSpeeds` 给 null）。若直接 `mapNotNull`，这颗点没了，它的 `breakBefore` 也
 * 没了，前一段的末点就会直连到新段里第一颗有值的点——图上凭空多一条横跨的直线，而这正是
 * 断点要防的。所以这里把断点攒着，顺延给下一个真正画出来的点。
 */
private inline fun List<ProfileSample>.mapPoints(build: (ProfileSample) -> PlotPoint?): List<PlotPoint> {
    val result = ArrayList<PlotPoint>(size)
    var pendingBreak = false
    forEach { sample ->
        pendingBreak = pendingBreak || sample.breaksBefore
        val point = build(sample) ?: return@forEach
        result += if (pendingBreak) point.copy(breakBefore = true) else point
        pendingBreak = false
    }
    return result
}

private fun displaySpeed(mps: Double, unit: SpeedUnit): Double =
    if (unit == SpeedUnit.METERS_PER_SECOND) mps else mps * 3.6

/**
 * 速度 → 色带上的一个颜色，与地图那条线同一个口径。
 *
 * 低于静止门限的一律取色带最慢端：`TrackColorScale.level` 也是这么处理的，
 * 两边不一致的话，图上慢速段的颜色会和地图上的对不上。
 */
private fun speedColor(mps: Double, scale: SpeedScale?): Int? {
    if (scale == null) {
        return null
    }
    val kmh = mps * 3.6
    if (kmh < scale.stationaryKmh) {
        return TrackPalette.colorAt(0.0)
    }
    val fraction = ChartMath.valueFraction(kmh, scale.minKmh, scale.maxKmh)
    return TrackPalette.colorAt(fraction.toDouble())
}

private fun formatYAxis(value: Double, tab: ChartTab, speedUnit: SpeedUnit): String = when (tab) {
    ChartTab.SPEED -> if (speedUnit == SpeedUnit.METERS_PER_SECOND) {
        String.format(Locale.US, "%.1f", value)
    } else {
        String.format(Locale.US, "%.0f", value)
    }

    ChartTab.ALTITUDE -> String.format(Locale.US, "%.0f", value)
}

private fun formatXAxis(value: Double, axis: ProfileAxis): String = when (axis) {
    ProfileAxis.DISTANCE -> if (value >= 1_000.0) {
        String.format(Locale.US, "%.1f", value / 1_000.0)
    } else {
        String.format(Locale.US, "%.0f", value)
    }

    ProfileAxis.TIME -> trackDurationText(value.toLong())
}

private fun yAxisTitle(tab: ChartTab, speedUnit: SpeedUnit): Int = when (tab) {
    ChartTab.SPEED -> if (speedUnit == SpeedUnit.METERS_PER_SECOND) {
        R.string.track_chart_y_speed_mps
    } else {
        R.string.track_chart_y_speed_kmh
    }

    ChartTab.ALTITUDE -> R.string.track_chart_y_altitude
}

private fun metersText(meters: Double): String =
    String.format(Locale.US, "%.1f", meters) + " m"
