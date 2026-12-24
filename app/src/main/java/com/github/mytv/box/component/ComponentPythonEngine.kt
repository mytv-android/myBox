package com.github.mytv.box.component

import android.content.Context
import com.github.catvod.crawler.Spider
import com.github.mytv.box.spider.py.PreparableEngine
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
 *
 * `api1` 的 revision 1 发布在包名迁移之前，入口类和它实现的接口都在旧包名 `com.mytv.box` 下：
 * 按新名字找不到入口时再找旧名字，已经发布、已经下载到设备上的组件不用重装也能用。
 */
class ComponentPythonEngine(context: Context, private val components: ComponentManager) : PythonEngine, PreparableEngine {

    private val app = context.applicationContext

    @Volatile
    private var engine: PythonEngine? = null

    override fun prepare() {
        if (engine == null) ensure()
    }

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
        val files = ensure()
        val loader = DexClassLoader(
            files.apk.path,
            app.codeCacheDir.path, // 7.x 用来放优化后的 dex；8.0 起忽略
            files.libDir.path,
            ComponentPythonEngine::class.java.classLoader,
        )
        components.markLoaded(RuntimeComponent.Python)
        return try {
            adapt(
                entryClass(loader)
                    .getConstructor(Context::class.java, String::class.java, String::class.java, String::class.java)
                    .newInstance(app, files.apk.path, files.libDir.path, components.dataDir(RuntimeComponent.Python).path),
            )
        } catch (e: InvocationTargetException) {
            val cause = e.targetException
            throw TvBoxException("Python 运行时组件加载失败：${cause.message ?: cause.javaClass.simpleName}", cause)
        } catch (e: ReflectiveOperationException) {
            throw TvBoxException("Python 运行时组件与当前版本不匹配，请在「设置 › 运行组件」里更新", e)
        } catch (e: ClassCastException) {
            throw TvBoxException("Python 运行时组件与当前版本不匹配，请在「设置 › 运行组件」里更新", e)
        }
    }

    private fun ensure(): InstalledFiles = try {
        components.ensureBlocking(RuntimeComponent.Python)
    } catch (e: Exception) {
        throw TvBoxException(e.message ?: "Python 运行时组件不可用", e)
    }

    internal companion object {
        const val ENTRY = "com.github.mytv.box.component.python.PythonComponent"

        /** 包名迁移前发布的组件（api1-r1）的入口。 */
        const val LEGACY_ENTRY = "com.mytv.box.component.python.PythonComponent"

        fun entryClass(loader: ClassLoader): Class<*> = try {
            loader.loadClass(ENTRY)
        } catch (e: ClassNotFoundException) {
            try {
                loader.loadClass(LEGACY_ENTRY)
            } catch (_: ClassNotFoundException) {
                throw e
            }
        }

        fun adapt(entry: Any): PythonEngine = when (entry) {
            is PythonEngine -> entry
            is com.mytv.box.spider.py.PythonEngine -> object : PythonEngine {
                override fun create(context: Context, siteKey: String, api: String, ext: String): Spider = entry.create(context, siteKey, api, ext)
            }
            else -> throw ClassCastException("${entry.javaClass.name} 没有实现 Python 引擎接口")
        }
    }
}
