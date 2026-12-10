package com.github.mytv.box.component

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.mytv.box.spider.py.PythonEngine
import com.github.mytv.box.tvbox.TvBoxException
import dalvik.system.DexClassLoader
import java.lang.reflect.InvocationTargetException

/**
 * 用 Python 运行时组件实现的 [PythonEngine]：第一次打开 .py 站点时按需下载组件，用 DexClassLoader 加载
 * 组件 APK（父加载器是本应用的，组件里的 Java 代码直接用宿主的 Spider / OkHttp / Gson），原生库从解压目录加载。
 *
 * 组件入口 `com.github.mytv.box.component.python.PythonComponent(Context, String apk, String libDir, String dataDir)`
 * 是 compat `api1` 的约定。Chaquopy 的原生库一个进程只能被一个 ClassLoader 加载，所以加载器只建一次。
 */
class ComponentPythonEngine(context: Context, private val components: ComponentManager) : PythonEngine {

    private val app = context.applicationContext

    @Volatile
    private var engine: PythonEngine? = null

    override fun create(context: Context, siteKey: String, api: String, ext: String): Spider {
        val python = engine ?: synchronized(this) { engine ?: load().also { engine = it } }
        return try {
            python.create(context, siteKey, api, ext)
        } catch (e: IllegalStateException) {
            // 组件自己的错误（下载失败、没有 Spider 类、依赖插件加载失败）：消息已经是给用户看的
            throw TvBoxException(e.message ?: "Python 爬虫加载失败", e)
        } catch (e: LinkageError) {
            throw TvBoxException("Python 运行时加载失败：${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    private fun load(): PythonEngine {
        val files = try {
            components.ensureBlocking(RuntimeComponent.Python)
        } catch (e: Exception) {
            throw TvBoxException(e.message ?: "Python 运行时组件不可用", e)
        }
        val loader = DexClassLoader(
            files.apk.path,
            app.codeCacheDir.path, // 7.x 用来放优化后的 dex；8.0 起忽略
            files.libDir.path,
            ComponentPythonEngine::class.java.classLoader,
        )
        components.markLoaded(RuntimeComponent.Python)
        return try {
            loader.loadClass(ENTRY)
                .getConstructor(Context::class.java, String::class.java, String::class.java, String::class.java)
                .newInstance(app, files.apk.path, files.libDir.path, components.dataDir(RuntimeComponent.Python).path) as PythonEngine
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            throw TvBoxException("Python 运行时组件加载失败：${cause.message ?: cause.javaClass.simpleName}", cause)
        } catch (e: ReflectiveOperationException) {
            throw TvBoxException("Python 运行时组件与当前版本不匹配，请在「设置 › 运行组件」里更新", e)
        } catch (e: ClassCastException) {
            throw TvBoxException("Python 运行时组件与当前版本不匹配，请在「设置 › 运行组件」里更新", e)
        }
    }

    private companion object {
        const val ENTRY = "com.github.mytv.box.component.python.PythonComponent"
    }
}
