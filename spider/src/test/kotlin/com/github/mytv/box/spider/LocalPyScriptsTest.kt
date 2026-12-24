package com.github.mytv.box.spider

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.github.mytv.box.tvbox.TvBoxException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [AllFilesAccessShadow::class])
class LocalPyScriptsTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        AllFilesAccessShadow.granted = false
    }

    @Test
    fun `网址原样交给引擎`() {
        assertEquals("https://example.com/a.py?extend=1", LocalPyScripts(context).locate("https://example.com/a.py?extend=1"))
    }

    @Test
    fun `读得到的本机文件给出真实路径并保留查询串`() {
        val file = File(context.filesDir, "py/世界听书.py").apply { parentFile!!.mkdirs(); writeText("class Spider: pass") }
        assertEquals("file://${file.path}?extend=1", LocalPyScripts(context).locate("file://${file.path}?extend=1"))
    }

    @Test
    fun `没有权限和文件不存在分开说`() {
        val api = "file:///storage/emulated/0/TVBoxOSC/tvbox/py/a.py"
        val denied = assertThrows(TvBoxException::class.java) { LocalPyScripts(context).locate(api) }
        assertTrue(denied.message!!, denied.message!!.contains("所有文件访问"))

        AllFilesAccessShadow.granted = true
        val missing = assertThrows(TvBoxException::class.java) { LocalPyScripts(context).locate(api) }
        assertTrue(missing.message!!, missing.message!!.startsWith("没有找到"))
    }
}
