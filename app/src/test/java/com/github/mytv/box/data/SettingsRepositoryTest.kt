package com.github.mytv.box.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class SettingsRepositoryTest {
    @Test
    fun `电视侧栏配置写入DataStore并能单独或随外观恢复默认`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = SettingsRepository(context)
        repository.resetTvNavigation()

        repository.updateTvNavigation { items ->
            TvNavLayout.setHidden(TvNavLayout.move(items, TvNavDestination.Mine, -1), TvNavDestination.Live, true)
        }
        val saved = repository.current().tvNavigation
        assertEquals(
            listOf(
                TvNavDestination.Home,
                TvNavDestination.Live,
                TvNavDestination.Search,
                TvNavDestination.Mine,
                TvNavDestination.Library,
            ),
            saved.map { it.destination },
        )
        assertEquals(listOf(TvNavDestination.Live), saved.filter { it.hidden }.map { it.destination })

        repository.resetTvNavigation()
        assertEquals(TvNavLayout.defaults(), repository.current().tvNavigation)

        repository.updateTvNavigation { TvNavLayout.setHidden(it, TvNavDestination.Search, true) }
        repository.resetAppearance()
        assertEquals(TvNavLayout.defaults(), repository.current().tvNavigation)
    }
}
