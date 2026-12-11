package com.github.mytv.box.component

import android.content.Context
import com.github.mytv.box.spider.node.NodeEngine
import com.github.mytv.box.tvbox.TvBoxException
import dalvik.system.DexClassLoader
import java.io.File
import java.lang.reflect.InvocationTargetException

/**
 * 用 Node 运行时组件实现的 [NodeEngine]：第一次添加 CatVodOpen 源时下载组件（nodejs-mobile 的 libnode.so
 * + 控制脚本桥），DexClassLoader 加载组件 APK，原生库从解压目录按绝对路径 `System.load`。
 *
 * 组件入口 `com.github.mytv.box.component.node.NodeComponent(String apk, String libDir, String dataDir)`
 * 是 compat 的约定（components/node，`node.compat` 变更时同步）。
 */
class ComponentNodeEngine(context: Context, private val components: ComponentManager) : NodeEngine {

    private val app = context.applicationContext

    @Volatile
    private var engine: NodeEngine? = null

    override fun load(hostScript: File, sourceDir: File, preferredPort: Int): String {
        val node = engine ?: synchronized(this) { engine ?: create().also { engine = it } }
        return try {
            node.load(hostScript, sourceDir, preferredPort)
        } catch (e: IllegalStateException) {
            throw TvBoxException(e.message ?: "Node 源启动失败", e)
        } catch (e: LinkageError) {
            throw TvBoxException("Node 运行时加载失败：${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    override fun unload() {
        runCatching { engine?.unload() }
    }

    private fun create(): NodeEngine {
        val files = try {
            components.ensureBlocking(RuntimeComponent.Node)
        } catch (e: Exception) {
            throw TvBoxException(e.message ?: "Node 运行时组件不可用", e)
        }
        val loader = DexClassLoader(
            files.apk.path,
            app.codeCacheDir.path,
            files.libDir.path,
            ComponentNodeEngine::class.java.classLoader,
        )
        components.markLoaded(RuntimeComponent.Node)
        return try {
            loader.loadClass(ENTRY)
                .getConstructor(String::class.java, String::class.java, String::class.java)
                .newInstance(files.apk.path, files.libDir.path, components.dataDir(RuntimeComponent.Node).path) as NodeEngine
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            throw TvBoxException("Node 运行时组件加载失败：${cause.message ?: cause.javaClass.simpleName}", cause)
        } catch (e: ReflectiveOperationException) {
            throw TvBoxException("Node 运行时组件与当前版本不匹配，请在「设置 › 运行组件」里更新", e)
        } catch (e: ClassCastException) {
            throw TvBoxException("Node 运行时组件与当前版本不匹配，请在「设置 › 运行组件」里更新", e)
        }
    }

    private companion object {
        const val ENTRY = "com.github.mytv.box.component.node.NodeComponent"
    }
}
