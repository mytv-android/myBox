plugins {
    // AGP 已由根工程的 com.android.application 放到构建类路径上，这里不能再写版本号
    id("com.android.library")
    alias(libs.plugins.chaquopy)
}

// Python 爬虫运行时（Chaquopy）。app 只有在 dependencies 里加上 project(":spider-py") 并把
// `ChaquopyEngine()` 传给 SpiderVodSourceProvider 时才会带上 CPython（每个 ABI 约十几 MB）。
android {
    namespace = "com.mytv.box.spider.python"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
        // Python 3.10 是 Chaquopy 默认版本，也是最后一批同时有 32 位（armeabi-v7a / x86）运行时与
        // lxml / ujson / pycryptodome 预编译轮子的版本——电视盒子大多是 32 位用户态
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

chaquopy {
    defaultConfig {
        version = "3.10"
        // 构建机上的 Python 3.10（主次版本必须一致）：-Pmybox.buildPython=<命令> 可覆盖，默认在 PATH 上找 python3.10
        buildPython(*(providers.gradleProperty("mybox.buildPython").orNull ?: "python3.10").split(' ').toTypedArray())
        pip {
            // pyramid 存量源直接 import 的库（规范 §7.13.8 依赖表）
            install("requests")
            install("lxml")
            install("ujson")
            install("pyquery")
            // jsonpath 0.82.2（MIT）在 PyPI 只有 sdist，Chaquopy 装不了：单文件原样放在 src/main/python/jsonpath.py
            install("cachetools")
            install("pycryptodome")
            install("beautifulsoup4")
        }
        pyc { src = true }
    }
}

dependencies {
    api(project(":spider"))

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
