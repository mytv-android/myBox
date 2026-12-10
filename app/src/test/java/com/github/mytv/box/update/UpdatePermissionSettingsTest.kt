package com.github.mytv.box.update

import android.app.Application
import android.content.Intent
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 授权页候选：电视 ROM 常常只剩系统安全设置里的全球「未知来源」开关。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UpdatePermissionSettingsTest {
    @Test fun `从带包名的专用页逐级退到系统安全设置`() {
        val intents = UpdateInstallPolicy.permissionSettingsIntents("com.github.mytv.box")
        assertEquals(
            listOf(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Settings.ACTION_SECURITY_SETTINGS,
            ),
            intents.map { it.action },
        )
        assertEquals("package:com.github.mytv.box", intents.first().data.toString())
        assertNull(intents[1].data)
        intents.forEach { assertTrue(it.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0) }
    }
}
