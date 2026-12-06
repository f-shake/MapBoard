plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.kotlin.android)
}

/**
 * 生成基线配置（Baseline Profile）的测试模块。
 *
 * 只做一件事：启动应用、滑动一下地图页，让 ART 把热点方法记下来写进 profile。
 * 生成的规则随 release 包进 `assets/dexopt/baseline.prof`，首装后第一次启动就按它编译，
 * 冷启动能省几百毫秒——这对 27 个图层的 Esri 地图页是实打实的体感差别。
 *
 * 用法（需要一台 API 28+ 的真机或模拟器连着）：
 *   .\gradlew.bat :baselineprofile:generateBaselineProfile
 */
android {
    namespace = "com.fshake.mapboard.baselineprofile"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true
}

baselineProfile {
    // 只用连着的那台设备（小米6 / 模拟器）；Gradle 托管设备要额外下载镜像，这里不需要
    useConnectedDevices = true
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.test.uiautomator)
}





