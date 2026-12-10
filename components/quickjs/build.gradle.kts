// ---------------------------------------------------------------------------------------------
// JS 引擎组件（QuickJS 原生库 libquickjs-android-wrapper.so）：只有原生库，不随 app 安装，按 ABI 各打一个 APK 发布到 GitHub Releases，
// app 第一次用到时下载、校验 SHA-256 后把 .so 解压到私有目录再 System.load。
// ---------------------------------------------------------------------------------------------
plugins {
    // AGP 已由根工程的 com.android.application 放到构建类路径上，这里不能再写版本号
    id("com.android.application")
}

@Suppress("UNCHECKED_CAST")
val component = (rootProject.extra["runtimeComponents"] as Map<String, Map<String, String>>).getValue("quickjs")
@Suppress("UNCHECKED_CAST")
val componentAbis = rootProject.extra["componentAbis"] as Map<String, String>

android {
    namespace = "com.github.mytv.box.component.quickjs"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()

    defaultConfig {
        applicationId = "com.github.mytv.box.component.quickjs"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = component.getValue("revision").toInt()
        versionName = "${component.getValue("compat")}-r${component.getValue("revision")}"
    }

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
            isMinifyEnabled = false
            // app 只校验清单里的 SHA-256、不看签名，组件统一用 debug 签名（不需要正式签名的 secrets）
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // 原生库压缩存放（下载小一半），app 下载后自己解压
    packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures { buildConfig = false }
    lint { checkReleaseBuilds = false }

    // AAR 把自己的测试脚本（test_*.js / test_*.mjs）放进了 assets，不打进组件
    androidResources { ignoreAssetsPatterns += "!test_*" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// 组件只取原生库，不需要 Kotlin 标准库与传递依赖里的类
configurations.configureEach {
    if (name.endsWith("RuntimeClasspath")) exclude(group = "org.jetbrains.kotlin")
}

androidComponents {
    onVariants { variant ->
        val abi = componentAbis.getValue(variant.flavorName!!)
        variant.outputs.forEach { output ->
            output.outputFileName.set("quickjs-${component.getValue("compat")}-r${component.getValue("revision")}-$abi.apk")
        }
    }
}

dependencies {
    // 只要 AAR 里的 jni/<abi>/libquickjs-android-wrapper.so；Java 绑定（wrapper-java）与 QuickJSLoader 在宿主 :spider 里
    implementation(libs.quickjs.android) { isTransitive = false }
}
