package com.github.mytv.box.component

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.catvod.crawler.Spider
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import com.github.mytv.box.spider.py.PythonEngine as CurrentEngine
import com.mytv.box.spider.py.PythonEngine as LegacyEngine

/** 已经发布的 api1-r1 组件是包名迁移前构建的：新旧两种入口都要加载得了。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ComponentPythonEngineTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val spider = object : Spider() {}

    private inner class Current : CurrentEngine {
        override fun create(context: Context, siteKey: String, api: String, ext: String): Spider = spider
    }

    private inner class Legacy : LegacyEngine {
        override fun create(context: Context, siteKey: String, api: String, ext: String): Spider = spider
    }

    /** 只认 [known] 里的类名，其余一律找不到。 */
    private class Loader(private val known: Map<String, Class<*>>) : ClassLoader() {
        override fun loadClass(name: String): Class<*> = known[name] ?: throw ClassNotFoundException(name)
    }

    @Test
    fun `入口先找新包名，找不到再找迁移前的`() {
        val both = Loader(mapOf(ComponentPythonEngine.ENTRY to Current::class.java, ComponentPythonEngine.LEGACY_ENTRY to Legacy::class.java))
        assertSame(Current::class.java, ComponentPythonEngine.entryClass(both))
        val published = Loader(mapOf(ComponentPythonEngine.LEGACY_ENTRY to Legacy::class.java))
        assertSame(Legacy::class.java, ComponentPythonEngine.entryClass(published))
        assertThrows(ClassNotFoundException::class.java) { ComponentPythonEngine.entryClass(Loader(emptyMap())) }
    }

    @Test
    fun `两种接口都能建出爬虫`() {
        assertSame(spider, ComponentPythonEngine.adapt(Current()).create(context, "k", "a.py", ""))
        assertSame(spider, ComponentPythonEngine.adapt(Legacy()).create(context, "k", "a.py", ""))
        assertThrows(ClassCastException::class.java) { ComponentPythonEngine.adapt("x") }
    }
}
