package com.github.mytv.box

import android.content.Intent
import android.app.UiModeManager
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.ViewCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.github.mytv.box.data.AppSettings
import com.github.mytv.box.share.ShareInbox
import com.github.mytv.box.data.ThemeMode
import com.github.mytv.box.system.sanitizeStatusBarTop
import com.github.mytv.box.ui.MyBoxApp
import com.github.mytv.box.ui.theme.LayoutOrientation
import com.github.mytv.box.ui.theme.UserInput
import com.github.mytv.box.ui.theme.orientationFor
import com.github.mytv.box.ui.theme.MyBoxTheme
import com.github.mytv.box.ui.theme.appColorScheme
import com.github.mytv.box.ui.theme.useDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {
    /** 外观设置读到了没有。读失败、超时也算读到（fail-open），不能把人卡在启动屏上。 */
    @Volatile private var settingsReady = false

    /** 启动时读到的外观设置：Compose 首帧就用它，和接管后的窗口底色一致，不会先按默认值画一帧再跳色。 */
    private val startSettings = mutableStateOf<AppSettings?>(null)

    /** 窗口底色的图层；颜色为 0 表示还没设过。 */
    private val windowSurface = ColorDrawable()

    override fun onCreate(savedInstanceState: Bundle?) {
        // 启动屏背景是颜色资源里的默认外观 surface；设置读到后换成用户实际外观的 surface 再放行
        val splash = installSplashScreen()
        // 系统栏透明，界面画到边缘；深浅色图标由 Compose 主题决定
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        // 三键导航时系统默认在导航条下垫一层对比度遮罩；底部导航本身是磨砂层（设计稿 2.2），一直铺到屏幕底边
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { !settingsReady }
        val container = appContainer
        if (savedInstanceState == null) {
            container.updates.checkOnLaunch()
            // 分享、「用 myBox 打开」、桌面小组件和长按图标的深链接（设计稿 S23）
            container.inbox.offer(ShareInbox.parse(this, intent))
        }
        val coldStart = savedInstanceState == null && intent?.action == Intent.ACTION_MAIN

        lifecycleScope.launch {
            var settings = AppSettings()
            try {
                settings = withTimeoutOrNull(SETTINGS_TIMEOUT_MS) { container.settings.settings.first() } ?: settings
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("MainActivity", "读取外观设置失败，按默认外观启动", e)
            } finally {
                runCatching { setWindowSurface(settings) }
                startSettings.value = settings
                settingsReady = true
            }
        }

        setContent {
            val start = startSettings.value ?: return@setContent
            val settings by container.settings.settings.collectAsStateWithLifecycle(start)
            // 布局模式：手动选了手机 / 平板 / 电视时锁定方向；播放页临时改方向后恢复到这里
            LaunchedEffect(settings.layoutMode) {
                val orientation = orientationFor(settings.layoutMode)
                if (requestedOrientation == LayoutOrientation.base) requestedOrientation = orientation
                LayoutOrientation.base = orientation
            }
            LaunchedEffect(settings.themeMode) { syncAppNightMode(settings.themeMode) }
            val coverSeed by container.settings.coverSeed.collectAsStateWithLifecycle()
            MyBoxTheme(settings, coverSeed?.let { Color(it) }) {
                // 窗口底色就是整个界面的底（页面自己不再铺一层 surface），换主题色时在同一帧里跟着换
                val surface = MaterialTheme.colorScheme.surface
                SideEffect(surface) { showWindowSurface(surface) }
                MyBoxApp(container, startInLive = coldStart && start.startInLive)
            }
        }
        // 状态栏已隐藏却仍上报异常大顶部 inset 的设备：在窗口边界统一扣掉，Compose 页面和 Material3 默认 insets 都不会再被撑出空白带
        val content = findViewById<android.view.View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
            val metrics = view.resources.displayMetrics
            insets.sanitizeStatusBarTop(metrics.heightPixels, metrics.density)
        }
    }

    // 记下最近一次操作的时间：换主题色这类整树重组的事等手停下来再做（[UserInput]）
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        UserInput.mark()
        return super.dispatchTouchEvent(ev)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        UserInput.mark()
        return super.dispatchKeyEvent(event)
    }

    override fun onStop() {
        super.onStop()
        appContainer.run { appScope.launch { settings.persistCoverSeed() } }
        // 切到后台：桌面小组件、长按图标、电视「继续观看」行立刻换成最新的观看进度
        appContainer.systemEntries.refreshNow()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        appContainer.inbox.offer(ShareInbox.parse(this, intent))
    }

    /** 按用户实际外观算 surface（与 [MyBoxTheme] 同一套逻辑），盖掉主题里的默认值。 */
    private fun setWindowSurface(settings: AppSettings) {
        val scheme = appColorScheme(this, settings, useDarkTheme(settings))
        showWindowSurface(scheme.surface)
    }

    /** 换窗口底色。只在第一次设背景，之后改同一个图层的颜色：重设背景会让系统重新布局整个窗口，主线程要等将近 10 ms。 */
    private fun showWindowSurface(color: Color) {
        val first = windowSurface.color == 0
        windowSurface.color = color.toArgb()
        if (first) window.setBackgroundDrawable(windowSurface)
    }

    /**
     * 把应用自己的深浅色告诉系统（Android 12+ 按应用保存）：下次冷启动系统画启动屏时就按它取 values / values-night
     * 的颜色，「应用设成深色、系统是浅色」这类自定义外观也不会先亮一下再变暗。跟随系统 = MODE_NIGHT_AUTO。
     */
    private fun syncAppNightMode(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val target = when (mode) {
            ThemeMode.System -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.Light -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.Dark -> UiModeManager.MODE_NIGHT_YES
        }
        runCatching { getSystemService(UiModeManager::class.java)?.setApplicationNightMode(target) }
            .onFailure { Log.w("MainActivity", "设置应用深浅色失败", it) }
    }

    private companion object {
        const val SETTINGS_TIMEOUT_MS = 1_500L
    }
}
