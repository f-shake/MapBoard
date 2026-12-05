plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

android {
    namespace = "com.fshake.mapboard.data"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
}

dependencies {
    implementation(project(":domain"))
    implementation(project(":contract"))

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.kotlinx.coroutines.android)

    // A2 起地图是主功能：Esri 与取瓦片的 HTTP 客户端都由 :data 持有
    // geoview-compose 只为拿 MapViewProxy（identify / 缩放都要它），:data 里不写 Composable
    implementation(libs.esri.maps)
    implementation(libs.esri.geoview.compose)
    // identify/缩放 走 MapViewProxy，它的容差参数是 compose 的 Dp——只要 ui-unit 这一个类型
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui.unit)
    implementation(libs.okhttp)
    // 偏好与设置用 JSON 存，键要能保留未知字段，所以直接操作 JsonObject
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.timber)
    implementation(libs.core.ktx)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
