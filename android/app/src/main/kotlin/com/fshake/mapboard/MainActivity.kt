package com.fshake.mapboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.fshake.mapboard.logging.CrashReportStore
import com.fshake.mapboard.ui.MapBoardApp
import com.fshake.mapboard.ui.theme.MapBoardTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * 唯一的 Activity：edge-to-edge + Compose 外壳。
 *
 * 不写 configChanges：旋转交给 ViewModel 与 rememberSaveable，地图对象由 ViewModel 持有。
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var crashReportStore: CrashReportStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MapBoardTheme {
                MapBoardApp(crashReportStore = crashReportStore)
            }
        }
    }
}
