package com.fshake.mapboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.navigation.DebugSpikeEntry
import com.fshake.mapboard.ui.MapBoardApp
import com.fshake.mapboard.ui.theme.MapBoardTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 唯一的 Activity：edge-to-edge + Compose 外壳。
 *
 * 不写 configChanges：旋转交给 ViewModel 与 rememberSaveable，探针地图自己靠 viewpointPersistence。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var buildInfo: BuildInfo

    @Inject
    lateinit var crashReportStore: CrashReportStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // 探针只在 debug 变体里存在（独立 Activity，由 debug 源集提供），release 里没有入口。
        val openSpike: (() -> Unit)? = if (BuildConfig.DEBUG) {
            { DebugSpikeEntry.open(this) }
        } else {
            null
        }
        setContent {
            MapBoardTheme {
                MapBoardApp(
                    buildInfo = buildInfo,
                    crashReportStore = crashReportStore,
                    onOpenSpike = openSpike,
                )
            }
        }
    }
}
