import java.util.Properties
import javax.xml.parsers.DocumentBuilderFactory
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.androidx.baselineprofile)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// 版本号只从仓库根的 Directory.Build.props 读，安卓侧不复制一份
val buildPropsFile = rootProject.file("../Directory.Build.props")
check(buildPropsFile.exists()) { "找不到 $buildPropsFile：安卓版本号必须来自仓库根 Directory.Build.props" }
val propsDoc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
    .newDocumentBuilder().parse(buildPropsFile)

fun prop(name: String): String {
    val nodes = propsDoc.getElementsByTagName(name)
    check(nodes.length > 0) { "Directory.Build.props 缺少 <$name>" }
    return nodes.item(0).textContent.trim()
}

val mapBoardVersion = prop("MapBoardReleaseVersion")
val mapBoardVersionCodeRaw = prop("MapBoardVersionCode")
val mapBoardVersionCode = mapBoardVersionCodeRaw.toIntOrNull()
    ?: throw GradleException("Directory.Build.props 的 MapBoardVersionCode 不是整数：$mapBoardVersionCodeRaw")

// 签名只从 android/local.properties 读；缺项时 debug 不受影响，release 直接失败
val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}
val signingKeyNames = listOf(
    "mapboard.keystoreFile",
    "mapboard.keystoreAlias",
    "mapboard.storePassword",
    "mapboard.keyPassword",
)
val hasReleaseSigning = signingKeyNames.all { !localProps.getProperty(it).isNullOrBlank() }
val presentSigningKeys = signingKeyNames.filter { !localProps.getProperty(it).isNullOrBlank() }

android {
    namespace = "com.fshake.mapboard"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.fshake.mapboard"
        minSdk = 28
        targetSdk = 36
        versionCode = mapBoardVersionCode
        versionName = mapBoardVersion
        // 诊断页要显示地图 SDK 版本，禁止在源码里写死
        buildConfigField("String", "ESRI_VERSION", "\"${libs.versions.esri.get()}\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(localProps.getProperty("mapboard.keystoreFile"))
                storePassword = localProps.getProperty("mapboard.storePassword")
                keyAlias = localProps.getProperty("mapboard.keystoreAlias")
                keyPassword = localProps.getProperty("mapboard.keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // 只有平板用：release 只打 arm64，省掉三个用不到的原生库（debug 保留全部 ABI 供 x86_64 模拟器）
            ndk {
                abiFilters += "arm64-v8a"
            }
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        abortOnError = true
        // 没有 baseline：任何新增 warning 都让门禁失败（0 warning 是当前状态）
        warningsAsErrors = true
        // 只发 arm64 是本项目的既定裁决（见 A2 计划 §2.1），不需要 ChromeOS 的 x86 支持
        disable += "ChromeOsAbiSupport"
        // 允许明文 http 是刻意的：自定义瓦片源常是内网/自建服务（见 res/xml/network_security_config.xml）
        disable += "InsecureBaseConfiguration"
        // 启动图标是满幅 PNG（A1 从原版资源导入），不满足 Material 的“留边剪影”要求。
        // 换自适应图标属于 A6 的视觉收口；本批只关掉这条检查，避免它把真正的 lint 问题淹掉。
        disable += "IconLauncherShape"
        // mina-core 的 jar 里带两个空的 checkClientTrusted/checkServerTrusted（它 SSL 支持的一部分）。
        // 这条检查确实会扫依赖 jar：去掉下面一行后实测报 2 errors，路径是
        // ~/.gradle/caches/.../org.apache.mina/mina-core/2.2.4/mina-core-2.2.4.jar。
        // 我们只用明文 FTP、没开 SslConfiguration，本项目源码里没有任何 X509TrustManager
        // （全仓 grep 为 0），所以这两条只会落在第三方字节码上
        disable += "TrustAllX509TrustManager"
    }

    packaging {
        resources {
            // Apache 的 ftpserver/ftplet/mina 三个 jar 各带一份 META-INF/DEPENDENCIES（内容相同），
            // 合并时会直接判冲突；这些许可证清单打进 APK 也没有运行期用途，统一剔除
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
            )
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

gradle.taskGraph.whenReady {
    // 只看真正打 release 包的任务；AGP 还有 bundleLibRuntimeToDirRelease 这类中间任务，不能被误判。
    // install/package 与 assemble 是兄弟任务（install 依赖 package，不依赖 assemble），
    // 所以 installRelease / packageRelease 也要算进来，否则那些路径会先出一个未签名的包再失败。
    val releaseTaskNames = setOf(
        "assembleRelease",
        "bundleRelease",
        "packageRelease",
        "installRelease",
    )
    val wantsRelease = allTasks.any { task ->
        task.name in releaseTaskNames || task.name.endsWith("ReleaseBundle")
    }
    if (!wantsRelease) {
        return@whenReady
    }
    // 签名问题只在真要打 release 时检查：debug 构建不能被模板里填了一半的 local.properties 拖垮
    if (!hasReleaseSigning) {
        val missing = signingKeyNames.filter { localProps.getProperty(it).isNullOrBlank() }
        throw GradleException(
            if (presentSigningKeys.isEmpty()) {
                "缺少 release 签名：请在 android/local.properties 填写 " +
                    "mapboard.keystoreFile / mapboard.keystoreAlias / mapboard.storePassword / mapboard.keyPassword"
            } else {
                "release 签名配置不完整，缺少：${missing.joinToString(" / ")}（见 android/local.properties）"
            },
        )
    }
    val keystore = rootProject.file(localProps.getProperty("mapboard.keystoreFile"))
    if (!keystore.isFile) {
        throw GradleException(
            "找不到签名文件：${keystore.absolutePath}（见 android/local.properties 的 mapboard.keystoreFile）",
        )
    }
}

baselineProfile {
    saveInSrc = true
}

dependencies {
    baselineProfile(project(":baselineprofile"))
    implementation(project(":domain"))
    implementation(project(":data"))
    // 地图回调里要用 contract 的 MapViewExtent（domain 用 implementation 引它，不传递）
    implementation(project(":contract"))

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.material3)
    // A4.1：工具栏/轨迹/设置的图标。BOM 把该工件 pin 在 1.7.8，debug 不跑 R8 会带上全量图标，
    // release 由 minify 按引用裁掉——代价只有 debug 包变大，换来的是不必自绘 14 个图标。
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation.compose)
    implementation(libs.hilt.nav.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.timber)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    // 前台服务用 NotificationCompat / ContextCompat（之前只靠 activity-compose 传递，显式声明更稳）
    implementation(libs.core.ktx)

    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)

    // A2 起地图是主功能，release 也带 Esri（SDK 本体由 :data 传递过来）
    implementation(libs.esri.geoview.compose)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}


