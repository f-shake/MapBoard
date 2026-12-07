package com.fshake.mapboard.ui.track

import android.content.Intent
import androidx.core.net.toUri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ShareCompat
import com.fshake.mapboard.R
import com.fshake.mapboard.domain.repo.TrackShareResult
import com.fshake.mapboard.ui.theme.MapBoardTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * 轨迹详情页：一个独立的 Activity，走正常任务栈（用户 2026-12-07 裁决）。
 *
 * 原来做成地图页上的全屏覆盖，好处是不用管任务栈，但代价是覆盖层要自己处理状态栏、
 * 背景与返回键，越弄越歪。独立 Activity 把这些交给系统。
 *
 * 返回时地图页**通常不重建**：新 Activity 盖上去只是让地图页 onPause/onStop，组合还在，
 * 回到前台接着用就行（`MapScreen` 在 ON_PAUSE 里只做 `saveState()`）。只有系统在后台把进程
 * 回收了，回来才会重读工程、重建图层。
 */
@AndroidEntryPoint
class TrackDetailActivity : ComponentActivity() {

    private val viewModel: TrackDetailViewModel by viewModels()
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.Main.immediate)

    /** 导出 GPX：系统文件选择器给的 uri 直接交给仓储写。 */
    private val exportPicker =
        registerForActivityResult(ActivityResultContracts.CreateDocument(GPX_MIME)) { uri ->
            val id = intent.getLongExtra(EXTRA_TRACK_ID, 0L)
            if (uri != null && id != 0L) {
                viewModel.export(id, uri.toString())
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val trackId = intent.getLongExtra(EXTRA_TRACK_ID, 0L)
        if (trackId == 0L) {
            finish()
            return
        }
        viewModel.load(trackId)
        setContent {
            MapBoardTheme {
                val detail by viewModel.detail.collectAsState()
                val state by viewModel.state.collectAsState()
                val failed by viewModel.failed.collectAsState()
                LaunchedEffect(failed) {
                    // 会话被人删掉/库坏了：给一条提示再退出，不要让人对着空白页
                    if (failed) {
                        android.widget.Toast.makeText(
                            this@TrackDetailActivity,
                            R.string.track_detail_load_failed,
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                        finish()
                    }
                }
                val current = detail
                val context = LocalContext.current
                // 预览地图每次进页面新建一套 Esri 对象（单所有者，不能与主地图共用）
                val previewSession = remember(current?.id) { if (current == null) null else viewModel.createPreviewSession() }
                val zoomSignal = remember(current?.id) { mutableStateOf(0) }
                // 游标动 → 预览图上的圆点跟着走（独立 Activity 化时漏掉的一半联动）
                val cursorIndex = state.chart?.cursorFraction?.let { fraction ->
                    val samples = state.chartProfile?.samples
                    if (samples.isNullOrEmpty()) null
                    else run {
                        val axis = state.chart?.axis ?: com.fshake.mapboard.domain.track.ProfileAxis.DISTANCE
                        samples[ChartMath.sampleIndexAtFraction(fraction, samples, axis, ChartMath.axisTicks(samples, axis))].sourceIndex
                    }
                }
                LaunchedEffect(cursorIndex, previewSession) {
                    val points = viewModel.previewGeometry()?.points
                    previewSession?.moveCursor(cursorIndex?.let { points?.getOrNull(it) })
                }
                LaunchedEffect(previewSession, current?.id) {
                    val geometry = viewModel.previewGeometry() ?: return@LaunchedEffect
                    val session = previewSession ?: return@LaunchedEffect
                    // 折线几何在后台线程算（两万点要几百毫秒，压主线程就是首帧卡顿）；
                    // 挂进 overlay 这一步回主线程做，Esri 的集合不在后台改
                    val draw = withContext(Dispatchers.Default) {
                        session.buildTrack(geometry.points, geometry.breaks, geometry.levels)
                    } ?: return@LaunchedEffect
                    session.showTrack(draw)
                    zoomSignal.value += 1
                }
                if (current != null) {
                    TrackDetailScreen(
                        detail = current,
                        state = state,
                        previewSession = previewSession,
                        exporter = viewModel.pageExporter(),
                        onBack = { finish() },
                        onAxis = viewModel::selectAxis,
                        onCursor = viewModel::moveCursor,
                        onExportGpx = { exportPicker.launch("${current.name}.gpx") },
                        onShareGpx = {
                            scope.launch {
                                when (val result = viewModel.share(current.id)) {
                                    is TrackShareResult.Ready -> ShareCompat.IntentBuilder(context)
                                        .setType(result.mimeType)
                                        .setStream(result.uri.toUri())
                                        .setChooserTitle(result.fileName)
                                        .startChooser()

                                    is TrackShareResult.Failed ->
                                        Timber.w("分享 GPX 失败：%s", result.error.userMessage())
                                }
                            }
                        },
                        onMessage = { text ->
                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier,
                        previewZoomSignal = zoomSignal.value,
                    )
                }
            }
        }
    }

    /**
     * 退出时把 Activity 自建的协程作用域收掉。
     *
     * 这里没用 `lifecycleScope`（那要多引一个 lifecycle-runtime-ktx 依赖），而是自己 cancel：
     * 分享这种一次性的活如果还在飞，页面已经没了，回调也不该再回来。
     */
    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TRACK_ID = "track_id"
        private const val GPX_MIME = "application/gpx+xml"

        /** 从列表打开一条轨迹的详情页。 */
        fun intent(context: android.content.Context, trackId: Long): Intent =
            Intent(context, TrackDetailActivity::class.java).putExtra(EXTRA_TRACK_ID, trackId)
    }
}
