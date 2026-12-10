// ---------------------------------------------------------------------------------------------
// Python 运行时组件（Chaquopy + pyramid 适配）：不随 app 安装，按 ABI 各打一个 APK，发布到 GitHub Releases，
// app 第一次打开 .py 站点时下载（DexClassLoader 加载本 APK 的 dex，原生库解压到 app 私有目录）。
// 组件只写 Java：宿主 API（catvod、OkHttp、Gson）compileOnly，运行时由宿主的 ClassLoader 提供。
// ---------------------------------------------------------------------------------------------
plugins {
    // AGP 已由根工程的 com.android.application 放到构建类路径上，这里不能再写版本号
    id("com.android.application")
    alias(libs.plugins.chaquopy)
}

@Suppress("UNCHECKED_CAST")
val component = (rootProject.extra["runtimeComponents"] as Map<String, Map<String, String>>).getValue("python")
@Suppress("UNCHECKED_CAST")
val componentAbis = rootProject.extra["componentAbis"] as Map<String, String>

android {
    namespace = "com.github.mytv.box.component.python"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "com.github.mytv.box.component.python"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = component.getValue("revision").toInt()
        versionName = "${component.getValue("compat")}-r${component.getValue("revision")}"
        // 端到端检查（src/androidTest）：组件当普通应用装上，直接用 PythonComponent 跑本地样例与真实 .py 源
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // 每个 ABI 一个 APK（Chaquopy 的 assets 也按 ABI 分，ABI split 分不开，只能用 flavor + abiFilters）。
    // Python 3.10 是 Chaquopy 默认版本，也是最后一批同时有 32 位（armeabi-v7a / x86）运行时与
    // lxml / ujson / pycryptodome 预编译轮子的版本——电视盒子大多是 32 位用户态
    flavorDimensions += "abi"
    productFlavors {
        componentAbis.forEach { (flavor, abi) ->
            create(flavor) {
                dimension = "abi"
                ndk { abiFilters += abi }
            }
        }
    }

    buildTypes {
        release {
            // Chaquopy 的类由 JNI 反射调用，组件代码又很少，不混淆
            isMinifyEnabled = false
            // app 只校验清单里的 SHA-256、不看签名，组件统一用 debug 签名（不需要正式签名的 secrets）
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // 原生库压缩存放（下载小一半），app 下载后自己解压
    packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures { buildConfig = false }
    lint { checkReleaseBuilds = false }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// 组件不带 Kotlin 标准库：宿主有（且被 R8 改过名），组件里只有 Java。测试 APK 自己带宿主的类，不排除
configurations.configureEach {
    if (name.endsWith("RuntimeClasspath") && !name.contains("Test")) exclude(group = "org.jetbrains.kotlin")
}

androidComponents {
    onVariants { variant ->
        val abi = componentAbis.getValue(variant.flavorName!!)
        variant.outputs.forEach { output ->
            output.outputFileName.set("python-${component.getValue("compat")}-r${component.getValue("revision")}-$abi.apk")
        }
    }
}

chaquopy {
    defaultConfig {
        version = component.getValue("version").substringAfter("Python ").substringBefore(' ')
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
    // 宿主提供：Spider / Proxy / OkHttp（catvod）、PythonEngine 接口、OkHttp、Gson
    compileOnly(project(":spider"))

    // 测试 APK 里放宿主的类，模拟 app 加载组件时的环境
    androidTestImplementation(project(":spider"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.kotlinx.coroutines.test)
}
