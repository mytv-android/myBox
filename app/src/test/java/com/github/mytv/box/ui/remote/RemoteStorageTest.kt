package com.github.mytv.box.ui.remote

import android.app.Application
import android.content.Context
import android.os.Environment
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class RemoteStorageTest {
    @Test
    fun `授权后远程文件根目录是共享存储而不是应用 data 目录`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shared = File(context.cacheDir, "shared-storage").apply { mkdirs() }

        val root = RemoteStorage.fileRoot(context, shared, fullAccess = true)

        assertEquals(shared, root)
        assertTrue(File(shared, Environment.DIRECTORY_DOWNLOADS).isDirectory)
        assertNotEquals(context.getExternalFilesDir(null), root)
    }

    @Test
    fun `未授权时继续使用应用专属 Download`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val shared = File(context.cacheDir, "shared-storage").apply { mkdirs() }

        val root = RemoteStorage.fileRoot(context, shared, fullAccess = false)

        assertEquals(File(context.getExternalFilesDir(null), Environment.DIRECTORY_DOWNLOADS), root)
        assertTrue(root.isDirectory)
    }

    @Test
    fun `授权入口优先打开本应用的所有文件访问设置`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        val intent = RemoteStorage.accessIntent(context)

        assertTrue(
            intent.action == Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION && intent.dataString == "package:${context.packageName}" ||
                intent.action == Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION,
        )
    }
}
