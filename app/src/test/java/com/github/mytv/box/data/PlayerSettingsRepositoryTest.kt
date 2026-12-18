package com.github.mytv.box.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlayerSettingsRepositoryTest {
    @Test
    fun `底部进度条默认关闭，可持久化、同步并随播放设置恢复默认`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = PlayerSettingsRepository(context)
        repository.resetPlayback()

        assertFalse(repository.settings.first().showBottomProgress)

        repository.setShowBottomProgress(true)
        assertTrue(repository.settings.first().showBottomProgress)
        assertTrue(repository.syncable().getValue("player_progress_bar").toBoolean())

        repository.applySyncable(mapOf("player_progress_bar" to "false"))
        assertFalse(repository.settings.first().showBottomProgress)

        repository.setShowBottomProgress(true)
        repository.resetPlayback()
        assertFalse(repository.settings.first().showBottomProgress)
    }

    @Test
    fun `后台听默认关闭，可持久化、同步并随播放设置恢复默认`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = PlayerSettingsRepository(context)
        repository.resetPlayback()

        assertFalse(repository.settings.first().backgroundListen)

        repository.setBackgroundListen(true)
        assertTrue(repository.settings.first().backgroundListen)
        assertTrue(repository.syncable().getValue("player_background_listen").toBoolean())

        repository.applySyncable(mapOf("player_background_listen" to "false"))
        assertFalse(repository.settings.first().backgroundListen)

        repository.setBackgroundListen(true)
        repository.resetPlayback()
        assertFalse(repository.settings.first().backgroundListen)
    }
}
