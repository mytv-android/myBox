package com.mytv.box

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mytv.box.data.AppSettings
import com.mytv.box.ui.MyBoxApp
import com.mytv.box.ui.theme.MyBoxTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // 系统栏透明，界面画到边缘；深浅色图标由 Compose 主题决定
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val container = appContainer
        if (savedInstanceState == null) container.updates.checkOnLaunch()
        setContent {
            val settings by container.settings.settings.collectAsStateWithLifecycle(AppSettings())
            MyBoxTheme(settings) { MyBoxApp(container) }
        }
    }
}
