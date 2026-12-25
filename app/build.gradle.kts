import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.variant.VariantOutputConfiguration
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val keystorePropertiesFile = rootProject.file("signing.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

val localKeystore = rootProject.file("keystore.jks")
val userKeystore = project.file(
    System.getenv("KEYSTORE") ?: keystoreProperties.getProperty("storeFile")
        ?: "keystore.jks"
)
val hasReleaseKeystore = userKeystore.exists() || localKeystore.exists()

@Suppress("UNCHECKED_CAST")
val runtimeComponents = rootProject.extra["runtimeComponents"] as Map<String, Map<String, String>>
val updateRepo = (project.findProperty("updateRepo") as String?) ?: "mytv-android/myBox"

// 安装包命名：软件名 + 版本号；versionCode 由 CI 的运行号注入（设计稿 S22：v1.0.131）
val appVersionName = "1.3"
val abis = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

android {
    namespace = "com.github.mytv.box"
    // material3 1.6 alpha、Coil 3.7 要求按 Android 37.2（次版本 API）编译
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "com.github.mytv.box"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = appVersionName
        vectorDrawables.useSupportLibrary = true
        // 应用内更新读取的地址；fork 自行构建时可以用 -PupdateRepo=owner/repo 指向自己的发布页
        buildConfigField("String", "UPDATE_REPO", "\"$updateRepo\"")
        // 运行组件（Python / BT / JS 引擎）的下载地址：GitHub Releases 的 components 标签（只按清单里的 SHA-256 校验）。
        // 本地测试可以 -Pmybox.componentsUrl=http://10.0.2.2:8800/components/ 指向自己的服务
        buildConfigField(
            "String",
            "COMPONENTS_URL",
            "\"${(project.findProperty("mybox.componentsUrl") as String?) ?: "https://github.com/$updateRepo/releases/download/components/"}\"",
        )
        runtimeComponents.forEach { (id, info) ->
            buildConfigField("String", "COMPONENT_COMPAT_${id.uppercase()}", "\"${info.getValue("compat")}\"")
        }
    }

    // 只出四个单 ABI 包（不再出通用包）：Python / BT / JS 引擎都不在安装包里了，按设备 ABI 选其一安装，
    // 应用内更新也按正在运行的 ABI 下载对应的包
    splits {
        abi {
            isEnable = true
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = false
        }
    }

    signingConfigs {
        create("release") {
            storeFile = if (userKeystore.exists()) userKeystore else localKeystore
            storePassword = System.getenv("KEYSTORE_PASSWORD")
                ?: keystoreProperties.getProperty("storePassword")
            keyAlias = System.getenv("KEY_ALIAS") ?: keystoreProperties.getProperty("keyAlias")
            keyPassword = System.getenv("KEY_PASSWORD") ?: keystoreProperties.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
        // 真机性能测量用：与 release 完全同配置（R8、非 debuggable），只多 profileable 和独立包名，
        // 可与正式版共存安装；./gradlew :app:assemblePerf
        create("perf") {
            initWith(getByName("release"))
            applicationIdSuffix = ".perf"
            isProfileable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // 字体不压缩：压缩存放时系统没法映射，roboto_flex.xml 的 9 个字重会各解压一份完整的 ttf 留在内存里
    // （共 16 MB），冷启动首帧也要等它们解压；不压缩只映射一份，安装包大 0.7 MB
    androidResources { noCompress += "ttf" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

androidComponents {
    onVariants { variant ->
        // 启动要用的类集中排在主 dex（src/main/baselineProfiles/startup-prof.txt）：少读几百页，R8 也不会把它们和
        // 只在高版本系统上用的类合并在一起（合并后在低版本上每次启动都要重新校验）
        variant.experimentalProperties.put("android.experimental.r8.dex-startup-optimization", true)
        variant.outputs.forEach { output ->
            val abi = output.filters
                .firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
                ?.identifier
            if (output.outputType == VariantOutputConfiguration.OutputType.ONE_OF_MANY) {
                output.outputFileName.set("myBox-$appVersionName${abi?.let { "-$it" }.orEmpty()}.apk")
            }
        }
    }
}

dependencies {
    implementation(project(":harness"))
    implementation(project(":tvbox"))
    implementation(project(":server"))
    // 媒体库协议层：Emby / Jellyfin、WebDAV、AList、SMB、刮削
    implementation(project(":media"))
    // type 3 / type 4 站点；Python 爬虫的运行时、JS 引擎的原生库是运行组件，按需下载（components/）
    implementation(project(":spider"))
    // Conflux JS 扩展（https://docs.conflux.one/）：扩展包、订阅与虚拟站点
    implementation(project(":conflux"))
    // 磁力 / BT（Java 绑定；libtorrent 原生库也是运行组件）
    implementation(project(":torrent"))
    // 投屏与远程管理协议层：DLNA 控制端与渲染端、/action 推送、文件管理、管理网页（设计稿 S17 / S19）
    implementation(project(":remote"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.navigation.suite)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.material.kolor)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.materials)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.exoplayer.dash)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media)
    implementation(libs.androidx.media3.exoplayer.rtsp)
    // FFmpeg 音频解码扩展（官方 media3 decoder_ffmpeg 源码 + 预编译 libffmpegJNI.so）
    implementation(project(":player-ffmpeg"))
    // FSPlayer 播放内核的 Java 绑定（AAR 里只有类，不含 libfsplayer.so；原生库走运行组件在线下发）
    implementation(files("libs/fsplayer-1.1.3.aar"))
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.window)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    // WorkManager：媒体库定期刮削、点播下载队列与追更检查；电视推送二维码（ZXing core）
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.zxing.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    // 系统入口（S23）：电视主屏的「继续观看」行（Watch Next）
    implementation(libs.androidx.tvprovider)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
}
