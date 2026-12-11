import java.util.Properties

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.ksp) apply false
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
    mapOf(
        "id" to "node",
        "compat" to componentProperties.getProperty("node.compat"),
        "version" to componentProperties.getProperty("node.version"),
    ),
    mapOf(
        "id" to "fsplayer",
        "compat" to componentProperties.getProperty("fsplayer.compat"),
        "version" to componentProperties.getProperty("fsplayer.version"),
    ),
).associate { info ->
    val id = info.getValue("id")
    val extra = mutableMapOf("revision" to componentProperties.getProperty("$id.revision"))
    // 某些组件官方预编译包不全 ABI（如 nodejs-mobile 没有 x86）：只发布 properties 里列出的 ABI
    componentProperties.getProperty("$id.abis")?.takeIf(String::isNotBlank)?.let { extra["abis"] = it.trim() }
    id to (info + extra)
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
