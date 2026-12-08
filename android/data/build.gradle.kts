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

    lint {
        abortOnError = true
        // 与 :app 同一口径：没有 baseline，新增 warning 就失败
        warningsAsErrors = true
        // mina-core 的 jar 里带空的 checkClientTrusted/checkServerTrusted，lint 会把它算到本模块头上；
        // 理由与可复现证据见 :app 的 lint 块
        disable += "TrustAllX509TrustManager"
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
    // 文件通道（A3）：FTP 服务端是纯 Java，JVM 单测能直接起真服务器、用真客户端连
    implementation(libs.ftpserver.core)
    // MINA 只依赖 slf4j-api；给个空绑定，避免 Android 上每次都打 StaticLoggerBinder 的告警
    implementation(libs.slf4j.nop)
    // A10：可选走 Google Play 服务的融合定位。只有设置里打开开关时才真正注册请求，
    // 但依赖必须在包里：运行期装不上 GMS，代码却要能用（见 GmsFusedLocationSource）
    implementation(libs.play.services.location)
    // 偏好与设置用 JSON 存，键要能保留未知字段，所以直接操作 JsonObject
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.timber)
    implementation(libs.core.ktx)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    // 协议级测试用真 FTP 客户端（和 FtpServer 自己的测试同款）
    testImplementation(libs.commons.net)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
