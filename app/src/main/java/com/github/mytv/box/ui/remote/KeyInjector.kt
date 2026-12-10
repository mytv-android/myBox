package com.github.mytv.box.ui.remote

import android.app.Instrumentation
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import com.github.mytv.box.remote.control.RemoteKey
import java.lang.ref.WeakReference
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** 手机遥控器上的键 → Android 键码（设计稿 S17 遥控页的方向盘、确认、返回、菜单、媒体键）。 */
object RemoteKeys {
    fun keyCode(key: RemoteKey): Int = when (key) {
        RemoteKey.UP -> KeyEvent.KEYCODE_DPAD_UP
        RemoteKey.DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        RemoteKey.LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        RemoteKey.RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        RemoteKey.OK -> KeyEvent.KEYCODE_DPAD_CENTER
        RemoteKey.BACK -> KeyEvent.KEYCODE_BACK
        RemoteKey.HOME -> KeyEvent.KEYCODE_HOME
        RemoteKey.MENU -> KeyEvent.KEYCODE_MENU
        RemoteKey.VOLUME_UP -> KeyEvent.KEYCODE_VOLUME_UP
        RemoteKey.VOLUME_DOWN -> KeyEvent.KEYCODE_VOLUME_DOWN
        RemoteKey.MUTE -> KeyEvent.KEYCODE_VOLUME_MUTE
        RemoteKey.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        RemoteKey.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
        RemoteKey.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        RemoteKey.REWIND -> KeyEvent.KEYCODE_MEDIA_REWIND
        RemoteKey.FAST_FORWARD -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
    }
}

/**
 * 把手机发来的按键送进本机界面。
 *
 * - 音量：直接调媒体音量（app 不在前台也能用，系统音量条会显示）；
 * - 返回：交给 Activity 的返回分发（和遥控器返回键一样一层层关）；
 * - 其它键：先用 [Instrumentation] 注入（走系统输入管线，弹出的卡片、对话框也能收到；只能注入到本应用的窗口），
 *   失败时退回在主线程上 `dispatchKeyEvent`。
 *
 * 只在 myBox 在前台时有效（[attach] / [detach] 由界面在 onStart / onStop 调）。
 */
class KeyInjector(context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var activity: WeakReference<ComponentActivity>? = null

    fun attach(activity: ComponentActivity) {
        this.activity = WeakReference(activity)
    }

    fun detach(activity: ComponentActivity) {
        if (this.activity?.get() === activity) this.activity = null
    }

    val inForeground: Boolean get() = activity?.get() != null

    fun inject(key: RemoteKey): Boolean {
        when (key) {
            RemoteKey.VOLUME_UP -> return adjust(AudioManager.ADJUST_RAISE)
            RemoteKey.VOLUME_DOWN -> return adjust(AudioManager.ADJUST_LOWER)
            RemoteKey.MUTE -> return adjust(AudioManager.ADJUST_TOGGLE_MUTE)
            else -> Unit
        }
        val act = activity?.get() ?: return false
        if (key == RemoteKey.BACK) return onMain { act.onBackPressedDispatcher.onBackPressed() }
        val code = RemoteKeys.keyCode(key)
        if (Looper.myLooper() != Looper.getMainLooper()) {
            val injected = runCatching { Instrumentation().sendKeyDownUpSync(code) }.isSuccess
            if (injected) return true
        }
        return onMain {
            val now = SystemClock.uptimeMillis()
            act.dispatchKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            act.dispatchKeyEvent(KeyEvent(now, SystemClock.uptimeMillis(), KeyEvent.ACTION_UP, code, 0))
        }
    }

    private fun adjust(direction: Int): Boolean = runCatching {
        audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI) ?: error("没有音频服务")
    }.isSuccess

    /** 媒体音量（0–100）与是否静音，DLNA 渲染端回报用。 */
    fun volumePercent(): Pair<Int, Boolean> {
        val a = audio ?: return 50 to false
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = a.getStreamVolume(AudioManager.STREAM_MUSIC)
        return (cur * 100 / max) to a.isStreamMute(AudioManager.STREAM_MUSIC)
    }

    fun setVolumePercent(percent: Int) {
        val a = audio ?: return
        val max = a.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        runCatching { a.setStreamVolume(AudioManager.STREAM_MUSIC, (percent.coerceIn(0, 100) * max + 50) / 100, AudioManager.FLAG_SHOW_UI) }
    }

    fun setMute(mute: Boolean) {
        runCatching { audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (mute) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0) }
    }

    private fun onMain(block: () -> Unit): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return runCatching(block).isSuccess
        val done = CountDownLatch(1)
        var ok = false
        main.post {
            ok = runCatching(block).isSuccess
            done.countDown()
        }
        return done.await(1_500, TimeUnit.MILLISECONDS) && ok
    }
}
