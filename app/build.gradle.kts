import com.android.build.api.variant.FilterConfiguration
import com.android.build.api.variant.ResValue
import com.android.build.api.variant.VariantOutputConfiguration
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// 签名：CI 从 secrets 还原 signing.properties 与 keystore.jks；本地没有时退回 debug 签名，保证能直接构建
val keystorePropertiesFile = rootProject.file("signing.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.isFile && keystorePropertiesFile.length() > 0) {
    FileInputStream(keystorePropertiesFile).use { keystoreProperties.load(it) }
}
val releaseKeystore = rootProject.file(
    System.getenv("KEYSTORE") ?: keystoreProperties.getProperty("storeFile") ?: "keystore.jks"
)
val releaseStorePassword = System.getenv("KEYSTORE_PASSWORD") ?: keystoreProperties.getProperty("storePassword")
val hasReleaseKeystore = releaseKeystore.isFile && releaseKeystore.length() > 0 && releaseStorePassword != null

// 安装包命名：软件名 + 版本号；versionCode 由 CI 的运行号注入（设计稿 S22：v1.0.131）
val appVersionName = "1.0"
val abis = listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")

android {
    namespace = "com.mytv.box"
    // material3 1.6 alpha、Coil 3.7 要求按 Android 37.2（次版本 API）编译
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "com.mytv.box"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = (System.getenv("VERSION_CODE") ?: "1").toInt()
        versionName = appVersionName
        vectorDrawables.useSupportLibrary = true
        // 应用内更新读取的地址；fork 自行构建时可以用 -PupdateRepo=owner/repo 指向自己的发布页
        buildConfigField(
            "String",
            "UPDATE_REPO",
            "\"${(project.findProperty("updateRepo") as String?) ?: "mytv-android/myBox"}\"",
        )
    }

    // 一次构建同时产出通用包和四个单 ABI 包；同一个 applicationId，按设备选其一安装
    splits {
        abi {
            isEnable = true
            reset()
            include(*abis.toTypedArray())
            isUniversalApk = true
        }
    }

    signingConfigs {
        create("release") {
            storeFile = releaseKeystore
            storePassword = releaseStorePassword
            keyAlias = System.getenv("KEY_ALIAS") ?: keystoreProperties.getProperty("keyAlias")
            keyPassword = System.getenv("KEY_PASSWORD") ?: keystoreProperties.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName(if (hasReleaseKeystore) "release" else "debug")
        }
        debug {
            applicationIdSuffix = ".debug"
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
        // 静态快捷方式的 targetPackage 用按变体生成的字符串资源（见下面 androidComponents）
        resValues = true
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    // QuickJS 绑定的 AAR 把自己的测试脚本（test_*.js / test_*.mjs）放进了 assets，不打进安装包
    androidResources { ignoreAssetsPatterns += "!test_*" }
    testOptions { unitTests.isReturnDefaultValues = true }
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
        // res/xml/shortcuts.xml 里的 targetPackage 不能用清单占位符：按变体生成字符串资源（debug 包带 .debug 后缀）
        variant.resValues.put(
            variant.makeResValueKey("string", "shortcut_target_package"),
            variant.applicationId.map { ResValue(it, null) },
        )
        variant.outputs.forEach { output ->
            val abi = output.filters
                .firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
                ?.identifier
            if (output.outputType == VariantOutputConfiguration.OutputType.UNIVERSAL ||
                output.outputType == VariantOutputConfiguration.OutputType.ONE_OF_MANY
            ) {
                output.outputFileName.set("myBox-$appVersionName${abi?.let { "-$it" }.orEmpty()}.apk")
            }
        }
    }
}

dependencies {
    implementation(project(":tvbox"))
    implementation(project(":server"))
    // 媒体库协议层：Emby / Jellyfin、WebDAV、AList、SMB、刮削
    implementation(project(":media"))
    // type 3 / type 4 站点；Python 爬虫（Chaquopy，每个 ABI 约 +17~22 MB）
    implementation(project(":spider"))
    implementation(project(":spider-py"))
    // 磁力 / BT（libtorrent 原生库，每个 ABI 约 +6 MB 压缩后）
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
    implementation(libs.androidx.media3.exoplayer.rtsp)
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
    // 系统入口（S23）：电视主屏的「继续观看」行（Watch Next）
    implementation(libs.androidx.tvprovider)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}
