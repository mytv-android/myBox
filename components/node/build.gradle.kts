// ---------------------------------------------------------------------------------------------
// Node 运行时组件（nodejs-mobile 的 libnode.so + 一个把 Java 调用转成 node::Start 的 JNI 小库）：
// 不随 app 安装，按 ABI 各打一个 APK 发布到 GitHub Releases，app 第一次添加 CatVodOpen 源时下载，
// 校验 SHA-256 后把 .so 解压到私有目录，按 libc++_shared → libnode → libmyboxnode 的顺序 System.load。
//
// nodejs-mobile 官方预编译包只有 armeabi-v7a / arm64-v8a / x86_64（没有 x86），组件也只出这三个 ABI；
// x86 设备会提示「发布页里还没有本机（x86）能用的 Node 运行时」。
// ---------------------------------------------------------------------------------------------
import java.io.File
import java.net.URI
import java.util.zip.ZipFile

plugins {
    // AGP 已由根工程的 com.android.application 放到构建类路径上，这里不能再写版本号
    id("com.android.application")
}

@Suppress("UNCHECKED_CAST")
val component = (rootProject.extra["runtimeComponents"] as Map<String, Map<String, String>>).getValue("node")

val nodeVersion = "18.20.4"
val nodeAbis = linkedMapOf("armv7" to "armeabi-v7a", "arm64" to "arm64-v8a", "x86_64" to "x86_64")
val nodeZipUrl = "https://github.com/nodejs-mobile/nodejs-mobile/releases/download/v$nodeVersion/nodejs-mobile-v$nodeVersion-android.zip"

val nodeRoot = layout.buildDirectory.dir("nodejs-mobile")
val nodeJniLibs = layout.buildDirectory.dir("node-jniLibs")

/**
 * 下载 nodejs-mobile 官方的 Android 预编译包并解出 `libnode.so` 与头文件。
 * 本地可用 `-Pmybox.nodeLibZip=<zip>` 指向已经下好的包（CI 直连 GitHub 就行）。
 */
val prepareNodeLibs = tasks.register("prepareNodeLibs") {
    inputs.property("nodeVersion", nodeVersion)
    inputs.property("localZip", (project.findProperty("mybox.nodeLibZip") as String?).orEmpty())
    outputs.dir(nodeRoot)
    outputs.dir(nodeJniLibs)
    doLast {
        val root = nodeRoot.get().asFile.apply { mkdirs() }
        val jni = nodeJniLibs.get().asFile.apply { mkdirs() }
        val local = (project.findProperty("mybox.nodeLibZip") as String?)?.let { file(it) }
        val zip = local?.takeIf { it.isFile } ?: layout.buildDirectory.file("nodejs-mobile-v$nodeVersion-android.zip").get().asFile
        if (!zip.isFile) {
            zip.parentFile?.mkdirs()
            println("下载 $nodeZipUrl")
            URI(nodeZipUrl).toURL().openStream().use { input -> zip.outputStream().use { input.copyTo(it) } }
        }
        ZipFile(zip).use { zf ->
            zf.entries().asSequence().forEach { entry ->
                val name = entry.name
                val target = when {
                    name.startsWith("include/") -> File(root, name)
                    name.matches(Regex("bin/(armeabi-v7a|arm64-v8a|x86_64)/libnode\\.so")) -> File(root, name)
                    else -> null
                } ?: return@forEach
                target.parentFile?.mkdirs()
                zf.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
            }
        }
        nodeAbis.values.forEach { abi ->
            val source = File(root, "bin/$abi/libnode.so")
            if (!source.isFile) error("nodejs-mobile 包里没有 $abi/libnode.so")
            File(jni, abi).mkdirs()
            source.copyTo(File(jni, "$abi/libnode.so"), overwrite = true)
        }
    }
}

android {
    namespace = "com.github.mytv.box.component.node"
    compileSdk {
        version = release(libs.versions.compileSdk.get().toInt()) {
            minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
        }
    }
    buildToolsVersion = libs.versions.buildTools.get()
    ndkVersion = "27.0.12077973"

    defaultConfig {
        applicationId = "com.github.mytv.box.component.node"
        minSdk = libs.versions.minSdk.get().toInt()
        targetSdk = libs.versions.targetSdk.get().toInt()
        versionCode = component.getValue("revision").toInt()
        versionName = "${component.getValue("compat")}-r${component.getValue("revision")}"
        // 端到端检查（src/androidTest）：在设备上真的起 Node、加载一条假源并访问它的 /config
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        externalNativeBuild {
            cmake {
                // libnode.so 依赖 libc++_shared.so；AGP 会把它一起打进组件
                arguments += "-DANDROID_STL=c++_shared"
                arguments += "-DNODE_ROOT=${File(layout.buildDirectory.get().asFile, "nodejs-mobile").absolutePath}"
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    flavorDimensions += "abi"
    productFlavors {
        nodeAbis.forEach { (flavor, abi) ->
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

    // AGP 9 不允许把 Provider 直接塞进 SourceSet；任务依赖由下面的 prepareNodeLibs 显式挂上
    sourceSets.getByName("main").jniLibs.srcDir(File(layout.buildDirectory.get().asFile, "node-jniLibs"))
    // 测试直接复用 app 里的宿主脚本，避免两份实现漂移
    sourceSets.getByName("androidTest").assets.srcDir(File(rootProject.projectDir, "app/src/main/assets/node"))

    // libnode.so 有 60 MB，压缩存放（下载小一半）；app 下载后自己解压
    packaging { jniLibs.useLegacyPackaging = true }
    buildFeatures { buildConfig = false }
    lint { checkReleaseBuilds = false }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// CMake 配置与合并原生库都要等 libnode 解压好
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach {
    dependsOn(prepareNodeLibs)
}
tasks.matching { it.name.startsWith("merge") && it.name.contains("JniLibFolders") }.configureEach {
    dependsOn(prepareNodeLibs)
}

androidComponents {
    onVariants { variant ->
        val abi = nodeAbis.getValue(variant.flavorName!!)
        variant.outputs.forEach { output ->
            output.outputFileName.set("node-${component.getValue("compat")}-r${component.getValue("revision")}-$abi.apk")
        }
    }
}

dependencies {
    // 宿主提供 NodeEngine 接口；运行时由宿主的 ClassLoader 提供
    compileOnly(project(":spider"))

    // 测试 APK 里放宿主的类，模拟 app 加载组件时的环境；debug 包也带上，组件类才能解析 NodeEngine
    androidTestImplementation(project(":spider"))
    debugImplementation(project(":spider"))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
