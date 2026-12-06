package com.fshake.mapboard.baselineprofile

import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 生成地图页的基线配置。
 *
 * 只覆盖“打开应用 → 等地图就绪 → 拖一下图”这一段：冷启动与首屏渲染是最值得预编译的部分，
 * 把整个交互都采进来只会让 profile 变胖、收益变薄。
 *
 * 跑法（连一台 API 28+ 的设备）：
 *   .\gradlew.bat :baselineprofile:generateBaselineProfile
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() {
        rule.collect(
            packageName = "com.fshake.mapboard",
        ) {
            pressHome()
            startActivityAndWait()
            // 地图加载与首帧：只等这一下，取的是“从启动到出图”的热点
            device.waitForIdle(5_000)
            // 拖动一次，把地图手势相关的路径也带进去
            device.swipe(540, 1200, 540, 800, 20)
            device.waitForIdle(3_000)
        }
    }
}

