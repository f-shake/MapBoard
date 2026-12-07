package com.fshake.mapboard.ui.track

import android.graphics.Rect
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.data.map.TrackPreviewSession
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackPoint
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.R
import com.fshake.mapboard.ui.coordinateText
import com.fshake.mapboard.ui.formatBytes
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbControl
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.trackDistanceText
import com.fshake.mapboard.ui.trackDurationText
import com.fshake.mapboard.ui.trackSpeedText
import com.fshake.mapboard.ui.UNKNOWN_VALUE
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * 详情页要用的一份只读快照。
 *
 * 单独一个类型而不是直接读 `TrackUiState` 的十几个字段：页面要的数字分落三处（会话行、
 * 统计、剖面），在这里合成一次，排版代码就只认这一份；也方便单测“缺省字段给什么”。
 */
data class TrackDetailUi(
    val id: Long,
    val name: String,
    val startedText: String,
    val endedText: String?,
    val stats: TrackStats,
    val gpxBytes: Long?,
    val lastPoint: TrackPoint?,
    val speedUnit: SpeedUnit,
)

/**
 * 轨迹详情页：一屏看完“这条轨迹是什么、长什么样、快慢与高低怎么变”。
 *
 * 它是独立 Activity：状态栏、返回键、转场交给系统。返回时地图页通常不重建——盖上去只是让它
 * onPause/onStop，组合还在；只有系统在后台回收了进程，回来才会重读工程、重建图层（A7 踩过
 * 那个卡顿）。2026-12-07 裁决用独立 Activity 换掉原来的“全屏覆盖”：覆盖层要自己管返回键、
 * 状态栏和转场，反而更不像一个页面。
 *
 * 布局跟着宽度走（用户 2026-12-07 裁决 Q6A）：窄屏单列，宽屏（约 720dp 以上）左边信息、
 * 右边预览图与曲线。
 */
@Composable
fun TrackDetailScreen(
    detail: TrackDetailUi,
    state: TrackUiState,
    previewSession: TrackPreviewSession?,
    exporter: TrackPageExporter,
    onBack: () -> Unit,
    onAxis: (com.fshake.mapboard.domain.track.ProfileAxis) -> Unit,
    onCursor: (Float?) -> Unit,
    onExportGpx: () -> Unit,
    onShareGpx: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
    previewZoomSignal: Int = 0,
) {
    // 返回键：独立 Activity 的系统返回本来就会 finish，这里接一层只是为了走同一条 onBack
    // （菜单里的“返回”和物理返回键的行为要一致，不能一个 finish 一个只收菜单）
    androidx.activity.compose.BackHandler(enabled = true, onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 整页导出要逐屏滚动，所以滚动状态必须由页面自己持有（两栏/单栏共用同一个）
    val scrollState = rememberScrollState()
    // 文案在这里取：Compose 的 lint 不允许在 lambda 里用 context.getString（换语言/字号时
    // 不会重新组合，拿到的可能是旧文案）
    val exportDoneText = stringResource(R.string.track_detail_export_done)
    val exportFailedText = stringResource(R.string.track_detail_export_failed)
    var pageRect by remember { mutableStateOf(Rect(0, 0, 0, 0)) }
    var menuOpen by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    // 导出图四周留白 = 页面的页边距（16dp），底色与页面一致：截图看上去才和屏幕上是同一张版面
    val exportPaddingPx = with(androidx.compose.ui.platform.LocalDensity.current) { MbSpacing.page.roundToPx() }
    val exportBackground = MaterialTheme.colorScheme.background.toArgb()

    /** 抓整页 → 存相册。失败只提示，不关页面、不动状态。 */
    /** 抓图范围 = 正文滚动区：状态栏、标题栏、导航栏都不进图。 */
    val captureContent: (androidx.compose.ui.layout.LayoutCoordinates) -> Unit = { coordinates ->
        val b = coordinates.boundsInWindow()
        pageRect = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
    }

    fun exportPage() {
        if (exporting) {
            return
        }
        exporting = true
        scope.launch {
            val window = context.findActivity()?.window
            val rect = pageRect
            val pieces = mutableListOf<Pair<Int, android.graphics.Bitmap>>()
            val original = scrollState.value
            // 逐屏滚动抓：PixelCopy 只能抓到屏幕上已经画出来的像素，一屏装不下整页
            if (window != null && rect.width() > 0 && rect.height() > 0) {
                var offset = 0
                while (true) {
                    scrollState.scrollTo(offset)
                    // 等一帧：滚动后才重绘，抓早了会拿到上一屏的画面
                    kotlinx.coroutines.delay(140)
                    val bitmap = exporter.capture(window, rect) ?: break
                    pieces += offset to bitmap
                    offset = nextScrollOffset(offset, rect.height(), scrollState.maxValue) ?: break
                }
                scrollState.scrollTo(original)
            }
            // 中途抓失败（capture 返回 null）就 break，所以必须核对覆盖范围：
            // 只有覆盖到“最后一屏 + 屏高”才算整页抓全，否则不写相册、不报成功
            val expected = if (window != null && rect.height() > 0) {
                scrollState.maxValue + rect.height()
            } else {
                Int.MAX_VALUE
            }
            val covered = coveredHeight(pieces.lastOrNull()?.first, rect.height())
            val complete = isPageCovered(covered, scrollState.maxValue, rect.height())
            // 导出的图四周留一圈留白：抓的是正文内框，不留就像文字顶在图边上
            val stitched = if (!complete) {
                null
            } else {
                exporter.stitch(pieces, rect.width(), expected, exportPaddingPx, exportBackground)
            }
            val saved = stitched != null && exporter.saveToGallery(stitched, detail.name)
            exporting = false
            onMessage(if (saved) exportDoneText else exportFailedText)
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)

    ) {
        val wide = maxWidth >= WIDE_LAYOUT_MIN_WIDTH
        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
        ) {
            DetailHeader(
                detail = detail,
                menuOpen = menuOpen,
                busy = exporting,
                onBack = onBack,
                onMenuOpen = { menuOpen = true },
                onMenuDismiss = { menuOpen = false },
                onExportImage = {
                    menuOpen = false
                    exportPage()
                },
                onExportGpx = {
                    menuOpen = false
                    onExportGpx()
                },
                onShareGpx = {
                    menuOpen = false
                    onShareGpx()
                },
            )
            HorizontalDivider()
            if (wide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = MbSpacing.page, vertical = MbSpacing.md)
                        .onGloballyPositioned(captureContent),
                    horizontalArrangement = Arrangement.spacedBy(MbSpacing.section),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        InfoSection(detail, state)
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        PreviewSection(previewSession, previewZoomSignal, onCursor)
                        Spacer(modifier = Modifier.height(MbSpacing.md))
                        ChartSection(state, onAxis, onCursor)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = MbSpacing.page, vertical = MbSpacing.md)
                        .onGloballyPositioned(captureContent),
                ) {
                    InfoSection(detail, state)
                    Spacer(modifier = Modifier.height(MbSpacing.lg))
                    PreviewSection(previewSession, previewZoomSignal, onCursor)
                    Spacer(modifier = Modifier.height(MbSpacing.lg))
                    ChartSection(state, onAxis, onCursor)
                }
            }
        }
    }
}

@Composable
private fun DetailHeader(
    detail: TrackDetailUi,
    menuOpen: Boolean,
    busy: Boolean,
    onBack: () -> Unit,
    onMenuOpen: () -> Unit,
    onMenuDismiss: () -> Unit,
    onExportImage: () -> Unit,
    onExportGpx: () -> Unit,
    onShareGpx: () -> Unit,
) {
    val backDescription = stringResource(R.string.track_detail_back)
    val moreDescription = stringResource(R.string.track_action_more)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MbSpacing.sm, vertical = MbSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(MbControl.primaryHeight)
                .semantics { contentDescription = backDescription }
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            com.fshake.mapboard.ui.components.MbIcon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = detail.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(
                    modifier = Modifier
                        .size(6.dp)
                        .background(color = MaterialTheme.colorScheme.primary, shape = CircleShape),
                )
                Spacer(modifier = Modifier.width(MbSpacing.xs))
                Text(
                    // 详情页只有已结束的轨迹能进（记录中的会话不给入口，用户 2026-12-07 裁决），
                    // 所以这里不需要“未结束”的分支
                    text = stringResource(R.string.track_detail_finished),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = " · ${detail.startedText}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Box {
            Box(
                modifier = Modifier
                    .size(MbControl.primaryHeight)
                    .semantics { contentDescription = moreDescription }
                    .clickable(enabled = !busy, onClick = onMenuOpen),
                contentAlignment = Alignment.Center,
            ) {
                com.fshake.mapboard.ui.components.MbIcon(
                    imageVector = Icons.Outlined.MoreVert,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuDismiss) {
                // 相册写入走 MediaStore 的 RELATIVE_PATH/IS_PENDING（API 29 起），低版本不给入口
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.track_detail_export_image)) },
                        onClick = onExportImage,
                    )
                }
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.track_detail_export_gpx)) },
                    onClick = onExportGpx,
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.track_action_share)) },
                    onClick = onShareGpx,
                )
            }
        }
    }
}

/**
 * 基本信息：这条轨迹是什么，以及它覆盖哪片范围、海拔高低、卫星与气压。
 *
 * 原先“位置与设备”是独立一组，2026-12-07 用户要求取消那一组的标题、内容全部并到
 * 基本信息的最下方：详情页只有一张字段表，不再分两段。
 *
 * 海拔给“最低/最高”（用户 2026-12-07 要求），不再给末点海拔：一颗点说明不了这条轨迹的
 * 高低，和经纬度只给四值边界是同一个理由。精度也一并去掉（同一裁决）。
 */
@Composable
private fun InfoSection(detail: TrackDetailUi, state: TrackUiState) {
    val stats = detail.stats
    // 运动用时/运动里程只有扫过全量点才算得出，所以和剖面共用一次构建（见 TrackProfile）
    val profile = state.chartProfile
    val bounds = profile?.bounds
    // 海拔取剖面里的极值：那是压过尖刺、和曲线同口径的数（GPS 高程开局常差几十米，
    // 直接拿原始读数会比图上的曲线低一大截）。降采样按桶保留极值，所以最低/最高不会丢。
    val altitudeRange = profile?.altitudeRangeMeters
        // 一颗点的轨迹连不成剖面，那颗点本身就是它的最高与最低
        ?: detail.lastPoint?.altitudeMeters?.let { it..it }
    SectionTitle(stringResource(R.string.track_detail_section_info))
    KeyValueGrid(
        items = buildList {
            add(stringResource(R.string.track_stat_distance) to trackDistanceText(stats.distanceMeters).resolve())
            add(stringResource(R.string.track_stat_duration) to trackDurationText(stats.durationMillis))
            add(
                stringResource(R.string.track_stat_moving_duration) to
                    (profile?.let { trackDurationText(it.movingMillis) } ?: UNKNOWN_VALUE),
            )
            add(stringResource(R.string.track_stat_points) to stats.pointCount.toString())
            add(stringResource(R.string.track_stat_speed_avg) to trackSpeedText(stats.avgSpeedMps, detail.speedUnit).resolve())
            add(
                stringResource(R.string.track_stat_speed_moving_avg) to
                    (profile?.movingAvgSpeedMps?.let { trackSpeedText(it, detail.speedUnit).resolve() } ?: UNKNOWN_VALUE),
            )
            add(stringResource(R.string.track_stat_speed_max) to trackSpeedText(stats.maxSpeedMps, detail.speedUnit).resolve())
            add(stringResource(R.string.track_stat_ascent) to meters(stats.ascentMeters))
            add(stringResource(R.string.track_detail_ended) to (detail.endedText ?: UNKNOWN_VALUE))
            add(
                stringResource(R.string.track_detail_gpx_size) to
                    (detail.gpxBytes?.let { formatBytes(it) } ?: UNKNOWN_VALUE),
            )
            // 以下原属“位置与设备”一组，并到表尾
            // 四个边界各占一格：六位小数两个拼成一行会在手机上被截断
            add(
                stringResource(R.string.track_stat_longitude_min) to
                    (bounds?.let { coordinateText(it.minLongitude) } ?: UNKNOWN_VALUE),
            )
            add(
                stringResource(R.string.track_stat_longitude_max) to
                    (bounds?.let { coordinateText(it.maxLongitude) } ?: UNKNOWN_VALUE),
            )
            add(
                stringResource(R.string.track_stat_latitude_min) to
                    (bounds?.let { coordinateText(it.minLatitude) } ?: UNKNOWN_VALUE),
            )
            add(
                stringResource(R.string.track_stat_latitude_max) to
                    (bounds?.let { coordinateText(it.maxLatitude) } ?: UNKNOWN_VALUE),
            )
            add(
                stringResource(R.string.track_stat_altitude_min) to
                    (altitudeRange?.let { meters(it.start) } ?: UNKNOWN_VALUE),
            )
            add(
                stringResource(R.string.track_stat_altitude_max) to
                    (altitudeRange?.let { meters(it.endInclusive) } ?: UNKNOWN_VALUE),
            )
            state.gnss?.let { gnss ->
                add(
                    stringResource(R.string.track_stat_gnss) to
                        stringResource(R.string.track_gnss_value, gnss.satellitesInFix, gnss.satellitesInView),
                )
            }
            state.barometer?.let { barometer ->
                add(
                    stringResource(R.string.track_stat_pressure) to
                        String.format(Locale.US, "%.1f hPa", barometer.pressureHpa),
                )
                add(
                    stringResource(R.string.track_stat_pressure_delta) to
                        String.format(Locale.US, "%+.1f m", barometer.deltaMeters),
                )
            }
        },
    )
}

/** 预览地图 + 图表。两者共用一个外框：游标在图上动，圆点在地图上走。 */
@Composable
private fun PreviewSection(
    session: TrackPreviewSession?,
    zoomSignal: Int,
    onCursor: (Float?) -> Unit,
) {
    SectionTitle(stringResource(R.string.track_detail_section_map))
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(PREVIEW_HEIGHT)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            // 地图上双击也清游标（用户 2026-12-07 要求）：与图面上双击同一个语义
            .pointerInput(session) {
                detectTapGestures(onDoubleTap = { onCursor(null) })
            },
    ) {
        if (session == null) {
            Text(
                text = stringResource(R.string.track_detail_map_unavailable),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.Center),
            )
        } else {
            TrackPreviewMap(session = session, zoomSignal = zoomSignal, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun ChartSection(
    state: TrackUiState,
    onAxis: (com.fshake.mapboard.domain.track.ProfileAxis) -> Unit,
    onCursor: (Float?) -> Unit,
) {
    SectionTitle(stringResource(R.string.track_detail_section_chart))
    TrackChartPanel(
        state = state,
        onAxis = onAxis,
        onCursor = onCursor,
    )
}

/**
 * 分区标题。
 *
 * 加粗是为了和字段名分开：字段名（labelSmall）与数值（titleSmall）字号本来就接近，
 * 标题再用同一档粗细，整页看起来就是一列列等价的文字，找不到分段在哪。
 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(bottom = MbSpacing.xs),
    )
}

/**
 * 两列的“标签 + 数值”表格。
 *
 * 不做成卡片：一屏要放十几个数字，卡片会给每个数字套一层边框，读起来更慢。
 */
@Composable
private fun KeyValueGrid(items: List<Pair<String, String>>) {
    Column(modifier = Modifier.fillMaxWidth()) {
        items.chunked(2).forEach { pair ->
            Row(modifier = Modifier.fillMaxWidth()) {
                KeyValueCell(pair[0].first, pair[0].second, Modifier.weight(1f))
                val second = pair.getOrNull(1)
                if (second != null) {
                    KeyValueCell(second.first, second.second, Modifier.weight(1f))
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun KeyValueCell(label: String, value: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // 占位符不是信息，点它复制出一串“—”只会让人以为复制坏了
    val copyable = value != UNKNOWN_VALUE
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.small)
            .then(
                if (copyable) {
                    Modifier.clickable { copyToClipboard(context, label, value) }
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(text = value, style = MaterialTheme.typography.titleSmall)
    }
}

/**
 * 点一下字段把数值复制走。
 *
 * 为什么按字段而不是整页一个“复制”按钮：用户要的常常就是某一个数（“刚才那段爬升多少”），
 * 整页复制还得自己再抠一遍。
 */
private fun copyToClipboard(context: android.content.Context, label: String, value: String) {
    val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
        as? android.content.ClipboardManager ?: return
    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
    // Android 13 起系统复制后会自己弹一个气泡，再补一个 Toast 就是两条提示叠在一起
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
        val activity = context.findActivity()
        val text = activity?.getString(R.string.track_detail_copied, value)
            ?: context.getString(R.string.track_detail_copied, value)
        android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()
    }
}

private fun meters(value: Double): String = String.format(Locale.US, "%.1f m", value)

/** 从 Context 里找出宿主的 Activity：`LocalContext` 常常是包了几层的 ContextWrapper。 */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var current: android.content.Context? = this
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) {
            return current
        }
        current = current.baseContext
    }
    return null
}

private val PREVIEW_HEIGHT = 180.dp

/** 宽屏阈值：720dp 以上左信息右图表（与计划 Q6A 一致）。 */
private val WIDE_LAYOUT_MIN_WIDTH = 720.dp
