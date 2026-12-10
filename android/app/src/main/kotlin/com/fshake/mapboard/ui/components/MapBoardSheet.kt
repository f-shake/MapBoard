package com.fshake.mapboard.ui.components

import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * 全应用统一的底部抽屉，直接建在 M3 [ModalBottomSheet] 上。
 *
 * 这一层存在的唯一原因：M3 1.4 的抽屉有两条“自己关掉”的手势路径（实测都能稳定复现）。
 *
 * 1. 打开动画还没走完时，抽屉的 `draggable` 会 `startDragImmediately`：手指碰一下就算开始拖，
 *    而那一刻的 offset 离 Hidden 更近，松手 settle 的结果就是关闭。表现为“抽屉刚弹出来还没
 *    到顶，手一碰（或者想立刻滚列表）它就没了”。
 * 2. 列表滚到边界时，内容滚动剩下的位移/速度会顺着嵌套滚动冒到抽屉上（M3 把
 *    `NestedScrollConnection` 挂在抽屉的 Surface 上）。表现为“快速甩到列表底部、回弹一下，
 *    抽屉被带走”。
 *
 * 对策分两层：[LockTouchUntilExpanded] 在打开动画期间把整个对话框窗口的触摸挡住；
 * [sheetScrollGuard] 把内容向上甩出去的那点余量和余速吃掉，不让它冒到抽屉的手势上。
 *
 * 另外顺手做一件事：[RequestMaxRefreshRate] 给抽屉窗口显式要最高刷新率。抽屉是独立
 * 对话框窗口，系统对它的刷新率有自己的判断（2026-12-08 小米14 上出现过一次 60Hz，
 * 重启后再也复现不出来）；显式要一次，至少不会因为我们没提过而被“省电策略”按到 60。
 *
 * 关抽屉的路子：点遮罩、返回键、在抽屉里任意位置往下拖（列表到顶后继续拖，抽屉跟着走）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MapBoardSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberMapBoardSheetState(),
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    contentWindowInsets: @Composable () -> WindowInsets = { BottomSheetDefaults.windowInsets },
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        modifier = modifier,
        sheetState = sheetState,
        dragHandle = dragHandle,
        contentWindowInsets = contentWindowInsets,
    ) {
        // 必须写在内容里：只有这段 lambda 是在抽屉自己的对话框窗口里组合的，
        // 在 MapBoardSheet 这一层取 LocalView 拿到的是下面那个 Activity 的视图，
        // 顺着 parent 找不到抽屉窗口（2026-12-08 实测：在函数体里调会一直“找不到对话框窗口”）
        LockTouchUntilExpanded(sheetState)
        RequestMaxRefreshRate()
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .sheetScrollGuard(),
        ) {
            content()
        }
    }
}

/** 抽屉状态：一律“全展开”或“隐藏”，不留半展开——半展开对本应用的列表没有意义。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberMapBoardSheetState(): SheetState =
    rememberModalBottomSheetState(skipPartiallyExpanded = true)

/**
 * 程序主动关抽屉用的入口：**先播收起动画，再把它从组合里摘掉**。
 *
 * 调用方普遍写成 `if (show) { MapBoardSheet(...) }`，若在回调里直接把 `show` 置 false，
 * 抽屉会在同一帧被移出组合，M3 的收起动画一步都跑不到——用户看到的就是“点一下瞬间消失”
 * （2026-12-10 用户报“点缩放到轨迹，抽屉关闭没有动画”）。先 `hide()` 等动画走完再改标志，
 * 才有和手势关闭一样的滑出效果。
 *
 * 只在**程序自己关**的时候用；点遮罩/返回键是由 M3 先收起、再回调 `onDismissRequest` 的，
 * 那两个路径照旧直接改标志即可（再套一层会多等一次）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun rememberAnimatedSheetDismiss(sheetState: SheetState, onDismiss: () -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    return remember(sheetState) {
        {
            scope.launch {
                try {
                    sheetState.hide()
                } finally {
                    // 动画被取消（比如宿主提前重建）也要把标志复位，否则抽屉会留在组合里
                    currentOnDismiss()
                }
            }
        }
    }
}

/**
 * 内容滚动的“止回阀”。
 *
 * 只挡**向上**的那一半（负 y）：手指往上滑、列表已经到底时的余量如果冒到抽屉上，
 * 抽屉就会被“甩到底再回弹”带走——这就是要修的毛病。
 *
 * 向下的一半（正 y）照常放行：列表滚到顶后继续往下拖，抽屉跟着走、松手就关，
 * 用户要的“任意位置往下拖都能关抽屉”就是这条路径。
 */
private fun Modifier.sheetScrollGuard(): Modifier = nestedScroll(SheetScrollGuard)

private object SheetScrollGuard : NestedScrollConnection {
    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset =
        if (source == NestedScrollSource.UserInput && available.y <= 0f) available else Offset.Zero

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
        if (available.y <= 0f) available else Velocity.Zero
}

/**
 * 打开动画期间锁住整个对话框窗口的触摸。
 *
 * 为什么不在 Compose 里拦：M3 的 `draggable` 在 down 事件上是 `requireUnconsumed = false`
 * 且在 Initial 阶段取事件，子节点再往前也拦不住它；能拦住它的只有窗口这一层。
 *
 * 代价要知道：这一小段（约等于打开动画的时长）里整个窗口都不收触摸，**点遮罩也关不掉**
 * ——遮罩画在同一个对话框窗口里，被这层盖住了。返回键不受影响（它不经过触摸分发）。
 * 换来的是“抽屉刚弹出来时碰一下就自己没了”这个硬毛病被彻底堵住。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LockTouchUntilExpanded(sheetState: SheetState) {
    val host = remember { SheetTouchLock() }
    val view = LocalView.current
    DisposableEffect(view) {
        host.attach(view)
        onDispose { host.detach() }
    }
    LaunchedEffect(sheetState) {
        // 展开动画结束后才放开；本来就是展开的（再次打开同一状态）立刻放开
        snapshotFlow { sheetState.currentValue }.first { it == SheetValue.Expanded }
        host.unlock()
    }
}

/** 往对话框的 DecorView 上盖一层透明视图，用完摘掉。查找失败就安静地不锁（退化为原来的行为）。 */
private class SheetTouchLock {
    private var overlay: View? = null

    fun attach(view: View) {
        if (overlay != null) return
        val decor = view.dialogWindow()?.decorView as? ViewGroup ?: run {
            Timber.w("抽屉：找不到对话框窗口，打开动画期间不锁触摸")
            return
        }
        val blocker = View(decor.context).apply {
            isClickable = true
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
        }
        decor.addView(blocker)
        overlay = blocker
    }

    fun unlock() {
        overlay?.let { blocker -> (blocker.parent as? ViewGroup)?.removeView(blocker) }
        overlay = null
    }

    fun detach() = unlock()
}

/**
 * 给抽屉窗口显式要最高刷新率。
 *
 * 抽屉是独立对话框窗口，系统对它的刷新率有自己的判断：2026-12-08 小米14 上出现过一次
 * 60Hz（16.65ms 一帧），重启之后再也复现不出来。既然窗口已经拿得到，就顺手把上限要到
 * 屏幕支持的最高值——至少不会因为“我们没提过”而被省电策略按到 60。
 *
 * 抽屉关掉时把原值还回去：这样只有抽屉开着的那一会儿被顶到最高，静止的列表页不会
 * 一直按 120Hz 合成。
 */
@Composable
private fun RequestMaxRefreshRate() {
    val view = LocalView.current
    val window = remember(view) { view.dialogWindow() }
    DisposableEffect(window) {
        val target = window ?: return@DisposableEffect onDispose { }
        @Suppress("DEPRECATION")
        val maxRefresh = target.windowManager.defaultDisplay?.supportedModes
            ?.maxOfOrNull { it.refreshRate } ?: 0f
        val previous = target.attributes.preferredRefreshRate
        if (maxRefresh > 0f && previous != maxRefresh) {
            val attributes = target.attributes
            attributes.preferredRefreshRate = maxRefresh
            target.attributes = attributes
            Timber.i("抽屉窗口请求最高刷新率：%.0fHz", maxRefresh)
        }
        onDispose {
            if (maxRefresh > 0f && previous != maxRefresh) {
                val attributes = target.attributes
                attributes.preferredRefreshRate = previous
                target.attributes = attributes
            }
        }
    }
}

/** 从抽屉内容里的 View 往上找到对话框窗口。 */
private fun View.dialogWindow(): Window? {
    var current: View? = this
    while (current != null) {
        if (current is DialogWindowProvider) return current.window
        current = current.parent as? View
    }
    return null
}
