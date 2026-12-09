import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
}

// ---------------------------------------------------------------------------------------------
// 签名：CI 从 secrets 还原 signing.properties 与 keystore.jks；本地没有时退回 debug 签名，保证能直接构建。
// 运行组件（components/*）不看签名（app 只校验清单里的 SHA-256），一律 debug 签名。
// ---------------------------------------------------------------------------------------------
val keystoreProperties = Properties().apply {
    val file = file("signing.properties")
    if (file.isFile && file.length() > 0) file.inputStream().use { load(it) }
}
val releaseKeystore = file(System.getenv("KEYSTORE") ?: keystoreProperties.getProperty("storeFile") ?: "keystore.jks")
val releaseStorePassword: String? = System.getenv("KEYSTORE_PASSWORD") ?: keystoreProperties.getProperty("storePassword")
extra["releaseSigning"] =
    if (releaseKeystore.isFile && releaseKeystore.length() > 0 && releaseStorePassword != null) {
        mapOf(
            "storeFile" to releaseKeystore.absolutePath,
            "storePassword" to releaseStorePassword,
            "keyAlias" to (System.getenv("KEY_ALIAS") ?: keystoreProperties.getProperty("keyAlias").orEmpty()),
            "keyPassword" to (System.getenv("KEY_PASSWORD") ?: keystoreProperties.getProperty("keyPassword").orEmpty()),
        )
    } else {
        emptyMap()
    }

// ---------------------------------------------------------------------------------------------
// 运行组件（Python 运行时 / BT 引擎 / JS 引擎）：不随 APK 安装，按 ABI 单独打包，发布在 GitHub Releases 的
// components 标签下，app 用到时再下载（app/.../component/ComponentManager.kt，工具 tools/components.py）。
//
// compat：宿主与组件之间的接口版本，宿主只装同一 compat 的组件；BT / JS 引擎的原生库要和宿主里的 Java 绑定
// 同版本，所以直接用库版本号。revision：同一 compat 下重新构建的序号（components/components.properties）。
// ---------------------------------------------------------------------------------------------
val componentProperties = Properties().apply {
    file("components/components.properties").reader(Charsets.UTF_8).use { load(it) }
}
val runtimeComponents: Map<String, Map<String, String>> = listOf(
    mapOf(
        "id" to "python",
        "compat" to componentProperties.getProperty("python.compat"),
        "version" to "Python ${componentProperties.getProperty("python.version")} · Chaquopy ${libs.versions.chaquopy.get()}",
    ),
    mapOf(
        "id" to "torrent",
        "compat" to libs.versions.libtorrent4j.get(),
        "version" to "libtorrent4j ${libs.versions.libtorrent4j.get()}",
    ),
    mapOf(
        "id" to "quickjs",
        "compat" to libs.versions.quickjs.get(),
        "version" to "QuickJS wrapper ${libs.versions.quickjs.get()}",
    ),
).associate { info ->
    val id = info.getValue("id")
    id to info + ("revision" to componentProperties.getProperty("$id.revision"))
}
extra["runtimeComponents"] = runtimeComponents
extra["componentAbis"] = linkedMapOf("armv7" to "armeabi-v7a", "arm64" to "arm64-v8a", "x86" to "x86", "x86_64" to "x86_64")

// CI 用：打印各组件的 id / compat / revision / version（JSON），决定哪些还没发布、需要构建
tasks.register("componentsInfo") {
    val json = runtimeComponents.values.joinToString(",", "[", "]") { info ->
        info.entries.joinToString(",", "{", "}") { (k, v) -> "\"$k\":\"${v.replace("\\", "\\\\").replace("\"", "\\\"")}\"" }
    }
    doLast { println(json) }
}
