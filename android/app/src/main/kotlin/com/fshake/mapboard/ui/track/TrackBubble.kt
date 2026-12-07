package com.fshake.mapboard.ui.track

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.model.SpeedUnit
import com.fshake.mapboard.domain.model.TrackStats
import com.fshake.mapboard.ui.components.MbIcon
import com.fshake.mapboard.ui.resolve
import com.fshake.mapboard.ui.theme.MbSpacing
import com.fshake.mapboard.ui.trackDistanceText
import com.fshake.mapboard.ui.trackDurationText
import com.fshake.mapboard.ui.trackSpeedText

/**
 * 记录中的可拖动气泡。
 *
 * 原来是一条顶部通栏横幅：它一直占着地图顶部一条，而记录时用户更常做的是“瞄一眼数字、
 * 继续看地图”。改成可拖动的小卡片后，默认停在右上、可以拖到任何角落、不需要时关掉；
 * 关掉之后“还在记录”由底栏“轨迹”按钮上的绿点与用时接替指示。
 *
 * 卡片内容固定三项：**用时、里程、速度**（没有点时显示“等待定位…”）。原版浮条只给
 * 用时/里程/速度三段，这里保持同样信息量；不显示点数（那是抽屉里的统计）。
 *
 * 拖动与点击的边界：整张卡片可拖（`detectDragGestures` 只在移动超过触摸阈值后生效），
 * 右上角的关闭叉是独立触控区，点按不会把卡片拖走。
 *
 * [offset] 由宿主持有（还要持久化），这里只负责把拖动换算成新位置并夹在屏幕内。
 */
@Composable
fun TrackBubble(
    stats: TrackStats?,
    /**
     * 每秒在走的用时；null = 不在记录。
     *
     * 不用 `stats.durationMillis` 直接显示：那个值只在落点时更新，GPS 停更就冻住
     * （见 [rememberRecordingClock]）。也**不再**因为“还没有点”而给 null：用户要求
     * 开始记录后计时立刻走，与是否定位到无关。
     */
    durationMillis: Long?,
    speedUnit: SpeedUnit,
    offset: DpOffset,
    onOffsetChange: (DpOffset) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    bottomReserve: Dp = 0.dp,
    /**
     * 最近一次定位距今多少秒；未到阈值就是 null。
     *
     * 为什么要显示它：里程与速度不动有两种原因——人没动（正常），或系统把定位掐了
     * （2026-12-07 小米14：锁屏三分钟只记下 2 米）。不把后者说出来，用户只会以为在记。
     *
     * 放在 `modifier` 之后：Compose 的 lint 要求 modifier 是第一个可选参数。
     */
    staleFixSeconds: Long? = null,
) {
    val density = LocalDensity.current
    // 边界用窗口尺寸（dp）而不是 Configuration.screenWidthDp：后者在分屏/手势导航下
    // 会把系统栏算进去，拖动时能拖到看不见的地方（lint 也直接判错）
    val windowSize = LocalWindowInfo.current.containerSize
    val windowWidth = with(density) { windowSize.width.toDp() }
    val windowHeight = with(density) { windowSize.height.toDp() }
    // 上边界要让开状态栏：拖到状态栏下面会压住系统图标，关闭叉也点不到
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var cardSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    // pointerInput 的 lambda 只在首次组合时捕获参数，拖动过程中必须读到最新的 offset
    val currentOffset by rememberUpdatedState(offset)

    val value = stats
    val hasPoint = value != null && value.pointCount > 0
    val duration = durationMillis?.let { trackDurationText(it) } ?: DURATION_PLACEHOLDER
    val detail = if (value == null || !hasPoint) {
        stringResource(R.string.track_state_waiting)
    } else {
        listOf(
            trackDistanceText(value.distanceMeters).resolve(),
            trackSpeedText(value.currentSpeedMps, speedUnit).resolve(),
        ).joinToString(SEPARATOR)
    }

    Surface(
        modifier = modifier
            .onGloballyPositioned { cardSize = it.size }
            .offset { IntOffset(offset.x.roundToPx(), offset.y.roundToPx()) }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    val cardWidth = with(density) { cardSize.width.toDp() }
                    val cardHeight = with(density) { cardSize.height.toDp() }
                    val maxX = (windowWidth - cardWidth).coerceAtLeast(0.dp)
                    // 下边界让开底栏（手机通栏时由宿主传入栏高），上边界让开状态栏
                    val minY = statusBarTop + 8.dp
                    val maxY = (windowHeight - cardHeight - bottomReserve).coerceAtLeast(minY)
                    onOffsetChange(
                        DpOffset(
                            (currentOffset.x + with(density) { dragAmount.x.toDp() }).coerceIn(0.dp, maxX),
                            (currentOffset.y + with(density) { dragAmount.y.toDp() }).coerceIn(minY, maxY),
                        ),
                    )
                }
            },
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        shadowElevation = 4.dp,
    ) {
        Box(
            modifier = Modifier
                .widthIn(min = 180.dp)
                .padding(start = MbSpacing.md, top = MbSpacing.sm, end = MbSpacing.xs, bottom = MbSpacing.sm),
        ) {
            // 右侧留出叉的位置：内层内容让出 36dp，叉贴在卡片内容区右上角
            Column(modifier = Modifier.padding(end = 36.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(
                        modifier = Modifier
                            .size(7.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape),
                    )
                    Spacer(modifier = Modifier.width(MbSpacing.xs))
                    // 两个 Text 同字号、按基线对齐：数字与汉字的字形高度不同，只靠顶对齐
                    // 会看起来一高一低（用户 2026-12-05 指出的就是这一处）
                    Text(
                        text = stringResource(R.string.track_state_recording),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Spacer(modifier = Modifier.width(MbSpacing.sm))
                    Text(
                        text = duration,
                        style = MaterialTheme.typography.labelLarge,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (staleFixSeconds != null) {
                    // 用错误色：这不是“走得慢”，是这一趟正在白记，必须一眼看见
                    Text(
                        text = stringResource(R.string.track_fix_stale, staleFixSeconds),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            // 关闭叉贴在卡片右上角：不再跟在时间后面，避免把“记录中 25:12”挤成三段
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(28.dp)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                MbIcon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.action_close),
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private const val SEPARATOR = " · "
private const val DURATION_PLACEHOLDER = "--:--"
