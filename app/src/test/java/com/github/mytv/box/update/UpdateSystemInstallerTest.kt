package com.github.mytv.box.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.github.mytv.box.data.SettingsRepository
import java.io.File
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 系统安装器兜底：先 content://，再 file://；两者都不再导出安装包。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class UpdateSystemInstallerTest {
    @Test fun `content URI 按 VIEW 到 INSTALL_PACKAGE 顺序并授予读权限`() {
        val uri = Uri.parse("content://com.github.mytv.box.fileprovider/update_packages/myBox-2.apk")
        val intents = UpdateInstallPolicy.apkInstallIntents(uri)

        assertEquals(listOf(Intent.ACTION_VIEW, Intent.ACTION_INSTALL_PACKAGE), intents.map { it.action })
        intents.forEach { intent ->
            assertEquals(uri, intent.data)
            assertEquals(UpdateInstallPolicy.APK_MIME, intent.type)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
            assertEquals(uri, intent.clipData!!.getItemAt(0).uri)
            assertTrue(intent.getBooleanExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, false))
        }
    }

    @Test fun `file URI 不携带 content 读权限并保留 NEW_TASK`() {
        val uri = Uri.fromFile(File("/data/user/0/com.github.mytv.box/files/updates/myBox-2.apk"))
        val intents = UpdateInstallPolicy.apkInstallIntents(uri)

        assertEquals(listOf(Intent.ACTION_VIEW, Intent.ACTION_INSTALL_PACKAGE), intents.map { it.action })
        intents.forEach { intent ->
            assertEquals("file", intent.data!!.scheme)
            assertTrue(intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0)
            assertFalse(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        }
    }

    @Test fun `content URI 全部失败后才尝试 file URI`() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val attempts = mutableListOf<Intent>()
        val context = object : ContextWrapper(base) {
            override fun startActivity(intent: Intent) {
                attempts += intent
                if (intent.data?.scheme == "content") throw ActivityNotFoundException("content blocked")
            }
        }
        val repo = UpdateRepository(context, SettingsRepository(context), OkHttpClient())
        val apk = File(base.filesDir, "updates/myBox-2.apk").apply {
            parentFile!!.mkdirs()
            writeText("apk")
        }
        val contentUri = Uri.parse("content://com.github.mytv.box.fileprovider/update_packages/myBox-2.apk")

        assertTrue(repo.launchApkIntent(apk, contentUri))
        assertEquals(listOf("content", "content", "file"), attempts.map { it.data!!.scheme })
        assertEquals(
            listOf(Intent.ACTION_VIEW, Intent.ACTION_INSTALL_PACKAGE, Intent.ACTION_VIEW),
            attempts.map { it.action },
        )
    }

    @Test fun `两种 URI 都失败时返回 false 并保留原 APK`() {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val attempts = mutableListOf<Intent>()
        val context = object : ContextWrapper(base) {
            override fun startActivity(intent: Intent) {
                attempts += intent
                throw ActivityNotFoundException("no installer")
            }
        }
        val repo = UpdateRepository(context, SettingsRepository(context), OkHttpClient())
        val apk = File(base.filesDir, "updates/myBox-2.apk").apply {
            parentFile!!.mkdirs()
            writeText("apk")
        }
        val contentUri = Uri.parse("content://com.github.mytv.box.fileprovider/update_packages/myBox-2.apk")

        assertFalse(repo.launchApkIntent(apk, contentUri))
        assertEquals(listOf("content", "content", "file", "file"), attempts.map { it.data!!.scheme })
        assertTrue(apk.exists())
    }

    @Test fun `清理旧版本导出副本但保留待安装 APK`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val repo = UpdateRepository(context, SettingsRepository(context), OkHttpClient())
        val external = File(context.getExternalFilesDir(null), "myBox-1.apk").apply { writeText("old") }
        val privateCopy = File(context.filesDir, "myBox-2.apk").apply { writeText("old") }
        val pending = File(context.filesDir, "updates/myBox-3.apk").apply {
            parentFile!!.mkdirs()
            writeText("pending")
        }
        val unrelated = File(context.filesDir, "settings.json").apply { writeText("keep") }

        repo.deleteExportedCopy()

        assertFalse(external.exists())
        assertFalse(privateCopy.exists())
        assertTrue(pending.exists())
        assertTrue(unrelated.exists())
    }
}
