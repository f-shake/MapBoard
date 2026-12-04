package com.fshake.mapboard.spike

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.arcgismaps.ArcGISEnvironment
import java.io.File

/**
 * 地图探针入口（仅 debug 源集，release 包不含本类与 Esri 依赖）。
 *
 * 用独立的 Activity 而不是主界面的一个路由，好处是：
 * 1. `adb shell am start -n com.fshake.mapboard.debug/com.fshake.mapboard.spike.MapSpikeActivity`
 *    可以直接拉起探针，不经过主界面；
 * 2. 探针崩溃不会把主界面一起带走，便于定位“是 Esri 的问题还是壳的问题”。
 */
class MapSpikeActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 必须在任何 ArcGIS 对象（ArcGISMap/Geodatabase/MapView）创建之前设置。
        // main 源集的 MapBoardApplication 不归 A1 spike 改，所以放在探针 Activity 里；重复设置是幂等的。
        ArcGISEnvironment.applicationContext = applicationContext

        // 与主界面一致走 edge-to-edge；系统栏留白由探针里的 Scaffold 消费。
        enableEdgeToEdge()

        // 探针数据固定从 filesDir/spike/layers.geodatabase 读（由 adb push + run-as 放入，不入库、不打包）。
        val databaseFile = File(filesDir, "spike/layers.geodatabase")
        setContent {
            MapSpikeScreen(databaseFile = databaseFile)
        }
    }
}
