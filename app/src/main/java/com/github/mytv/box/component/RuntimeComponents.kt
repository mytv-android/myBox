package com.github.mytv.box.component

import android.content.Context
import android.os.Build
import android.os.Process
import com.github.mytv.box.BuildConfig
import kotlinx.serialization.Serializable
import java.io.File
import java.io.IOException

// ---------------------------------------------------------------------------------------------
// 运行组件：Python 运行时、BT 引擎、JS 引擎、FSPlayer 播放内核不随安装包分发，按 ABI 单独打包发布在 GitHub Releases 的
// components 标签下（CI：.github/workflows/build.yml 的 components 任务，工具 tools/components.py），
// app 第一次用到时下载、校验后加载。
// ---------------------------------------------------------------------------------------------

/** 一个运行组件。[compat] 是宿主能用的接口版本（构建时从 components/components.properties 与依赖版本生成）。 */
enum class RuntimeComponent(val key: String, val title: String, val usage: String, val compat: String) {
    Python("python", "Python 运行时", "打开 .py 站点（Python 爬虫）时用", BuildConfig.COMPONENT_COMPAT_PYTHON),
    Torrent("torrent", "BT 引擎", "播放磁力、种子、迅雷链接时用", BuildConfig.COMPONENT_COMPAT_TORRENT),
    QuickJs("quickjs", "JS 引擎", "打开 JS / drpy 站点和部分 jar 站点时用", BuildConfig.COMPONENT_COMPAT_QUICKJS),
    Node("node", "Node 运行时", "打开 CatVodOpen JS 源（index.js.md5）时用", BuildConfig.COMPONENT_COMPAT_NODE),
    FsPlayer("fsplayer", "FSPlayer 播放内核", "在播放器「更多 › 播放内核」里选 FSPlayer 时用", BuildConfig.COMPONENT_COMPAT_FSPLAYER),
    ;

    companion object {
        fun of(key: String): RuntimeComponent? = entries.firstOrNull { it.key == key }
    }
}

/** CI 生成的 components.json（schema = mybox.components）。旧 compat 的条目会一直保留，旧版 app 仍能下载。 */
@Serializable
data class ComponentsManifest(
    val schema: String = "",
    val updatedAt: String = "",
    /** 备用下载前缀（拼在完整地址前面），随清单更新，不用发新版 app。 */
    val mirrors: List<String> = emptyList(),
    val components: List<ComponentRelease> = emptyList(),
) {
    /** 本机能用的最新一版：同 id、同 compat、有 [abi] 的文件，revision 最大。 */
    fun latest(component: RuntimeComponent, abi: String): ComponentRelease? =
        components.filter { it.id == component.key && it.compat == component.compat && abi in it.files }
            .maxByOrNull { it.revision }

    companion object {
        const val SCHEMA = "mybox.components"
    }
}

@Serializable
data class ComponentRelease(
    val id: String,
    val compat: String,
    val revision: Int,
    val version: String = "",
    /** ABI（arm64-v8a / armeabi-v7a / x86 / x86_64）→ 文件。 */
    val files: Map<String, ComponentFile> = emptyMap(),
)

@Serializable
data class ComponentFile(val name: String, val size: Long = 0, val sha256: String)

/** 已安装的组件（installed.json）。[dir] 是 `components/<id>/` 下的目录名。 */
@Serializable
data class InstalledComponent(
    val id: String,
    val compat: String,
    val revision: Int,
    val version: String = "",
    val abi: String,
    val dir: String,
    val size: Long = 0,
    val installedAt: Long = 0,
)

/** 已安装组件在磁盘上的位置：`component.apk`（只读）与解压出来的 `lib/` 下的 .so。 */
class InstalledFiles(val record: InstalledComponent, val dir: File) {
    val apk: File get() = File(dir, "component.apk")
    val libDir: File get() = File(dir, "lib")
    val isComplete: Boolean get() = apk.isFile && (libDir.listFiles()?.isNotEmpty() == true)
}

sealed interface ComponentTask {
    data class Downloading(val read: Long, val total: Long) : ComponentTask
    data object Verifying : ComponentTask
    data class Failed(val message: String) : ComponentTask
}

/** 设置页「运行组件」一行的状态。 */
data class ComponentStatus(
    val component: RuntimeComponent,
    val installed: InstalledComponent?,
    /** 清单里本机能用的最新一版；还没拿到清单时为 null。 */
    val latest: ComponentRelease?,
    /** 本进程已经加载（原生库卸不掉）：不能删除，更新要重启后生效。 */
    val loaded: Boolean,
    val task: ComponentTask?,
) {
    val busy: Boolean get() = task is ComponentTask.Downloading || task is ComponentTask.Verifying
    val updateAvailable: Boolean get() = installed != null && latest != null && latest.revision > installed.revision
}

class ComponentException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** 本进程实际运行的 ABI（组件的原生库必须与它一致）。 */
object DeviceAbi {
    val SUPPORTED = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")

    /** 原生库目录名（`.../lib/arm64`）就是安装时选定的指令集，比 SUPPORTED_ABIS 准（32 位用户态、转译）。 */
    private val BY_INSTRUCTION_SET = mapOf("arm64" to "arm64-v8a", "arm" to "armeabi-v7a", "x86_64" to "x86_64", "x86" to "x86")

    fun current(context: Context): String {
        val dir = context.applicationInfo.nativeLibraryDir?.let { File(it).name }
        BY_INSTRUCTION_SET[dir]?.let { return it }
        val abis = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        return abis.firstOrNull { it in SUPPORTED } ?: Build.SUPPORTED_ABIS.firstOrNull { it in SUPPORTED } ?: "arm64-v8a"
    }
}
