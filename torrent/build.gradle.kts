plugins {
    // AGP 已由根工程的 com.android.application 放到构建类路径上，这里不能再写版本号
    id("com.android.library")
}

// 磁力 / BT / 迅雷链接播放（设计稿 S11，规范 §5.10）：libtorrent4j 顺序下载，经本地服务按 Range 边下边播。
android {
    namespace = "com.mytv.box.torrent"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// 单元测试在桌面 JVM 上跑真的 libtorrent（本机做种 + 本机下载）：按构建机系统取对应的原生库解压出来
val torrentNative: Configuration by configurations.creating
val hostOs: String = System.getProperty("os.name").lowercase()

dependencies {
    api(project(":tvbox"))
    implementation(project(":server"))
    api(libs.libtorrent4j)
    // 原生库是带 lib/<abi>/libtorrent4j.so 的 jar，AGP 按 ABI 打进 APK
    implementation(libs.libtorrent4j.android.arm)
    implementation(libs.libtorrent4j.android.arm64)
    implementation(libs.libtorrent4j.android.x86)
    implementation(libs.libtorrent4j.android.amd64)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    torrentNative(
        when {
            hostOs.contains("windows") -> libs.libtorrent4j.windows
            hostOs.contains("mac") -> libs.libtorrent4j.macos
            else -> libs.libtorrent4j.linux
        },
    ) { isTransitive = false }
}

val extractTorrentNative by tasks.registering(Copy::class) {
    from({ torrentNative.map { zipTree(it) } })
    include("**/*.so", "**/*.dll", "**/*.dylib")
    // linux 的 jar 里同时有 arm 与 x86_64，只要 x86_64（CI 与开发机）
    exclude("lib/arm/**")
    eachFile { path = name }
    includeEmptyDirs = false
    into(layout.buildDirectory.dir("torrent-native"))
}

tasks.withType<Test>().configureEach {
    dependsOn(extractTorrentNative)
    val dir = layout.buildDirectory.dir("torrent-native")
    doFirst {
        val lib = dir.get().asFile.listFiles()?.firstOrNull()
        if (lib != null) systemProperty("libtorrent4j.jni.path", lib.absolutePath)
    }
}
