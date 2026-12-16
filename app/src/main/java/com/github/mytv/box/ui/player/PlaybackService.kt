package com.github.mytv.box.ui.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media3.common.C
import androidx.media3.common.Player
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.mytv.box.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 系统媒体通知上显示的信息（设计稿 S10：封面、片名与集数）。 */
data class PlaybackMeta(val title: String, val episode: String? = null, val pic: String? = null)

/**
 * 播放中的前台服务（设计稿 S10）：持有 MediaSessionCompat，系统媒体通知、锁屏与蓝牙按键都能控制播放，
 * 进程在后台时不被回收。播放器本身仍归播放页所有，这里只通过 [bind] 拿到 Media3 Player 代理。
 */
class PlaybackService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSessionCompat? = null
    private var player: KernelPlayer? = null
    private var artwork: Bitmap? = null
    private var artworkUrl: String? = null
    private var backgroundListen = false
    private var backgroundActive = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    private val listener = object : KernelListener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = refresh()
        override fun onPlaybackStateChanged(state: Int) = refresh()
    }

    private val callback = object : MediaSessionCompat.Callback() {
        override fun onPlay() { player?.play() }
        override fun onPause() { player?.pause() }
        override fun onSeekTo(pos: Long) { player?.seekTo(pos) }
        override fun onStop() {
            player?.pause()
            stopSelf()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        current = this
        createChannel()
        session = MediaSessionCompat(this, "mybox").apply {
            setCallback(callback)
            isActive = true
        }
        backgroundListen = pendingListen
        backgroundActive = pendingBackground
        attach(pendingPlayer)
        refresh()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> if (player?.isPlaying == true) player?.pause() else player?.play()
            ACTION_REWIND -> player?.let { it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) }
            ACTION_FORWARD -> player?.let { p -> p.seekTo(p.currentPosition + 10_000) }
            ACTION_STOP -> {
                player?.pause()
                stopSelf()
            }
            else -> attach(pendingPlayer)
        }
        refresh()
        return START_STICKY
    }

    override fun onDestroy() {
        player?.removeListener(listener)
        player = null
        releaseLocks()
        session?.isActive = false
        session?.release()
        session = null
        scope.cancel()
        if (current === this) current = null
        super.onDestroy()
    }

    private fun attach(p: KernelPlayer?) {
        if (player === p) return
        player?.removeListener(listener)
        player = p
        p?.addListener(listener)
        artwork = null
        artworkUrl = null
        loadArtwork(pendingMeta?.pic)
    }

    private fun loadArtwork(url: String?) {
        if (url.isNullOrBlank() || url == artworkUrl) return
        artworkUrl = url
        artwork = null
        scope.launch {
            val request = ImageRequest.Builder(this@PlaybackService).data(url).allowHardware(false).build()
            val result = runCatching { SingletonImageLoader.get(this@PlaybackService).execute(request) }.getOrNull()
            if (result is SuccessResult && artworkUrl == url) {
                artwork = runCatching { result.image.toBitmap() }.getOrNull()
                refresh()
            }
        }
    }

    /** 按当前播放状态刷新会话与通知；播放器不在或页面已经离开时退出。 */
    private fun refresh() {
        val p = player ?: run { releaseLocks(); stopSelf(); return }
        val meta = pendingMeta
        loadArtwork(meta?.pic)

        val duration = p.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        val playing = p.isPlaying
        updateLocks(p)
        val state = when {
            p.playbackState == Player.STATE_BUFFERING -> PlaybackStateCompat.STATE_BUFFERING
            playing -> PlaybackStateCompat.STATE_PLAYING
            p.playbackState == Player.STATE_ENDED -> PlaybackStateCompat.STATE_STOPPED
            else -> PlaybackStateCompat.STATE_PAUSED
        }
        val actions = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_STOP
        session?.apply {
            setMetadata(
                MediaMetadataCompat.Builder()
                    .putString(MediaMetadataCompat.METADATA_KEY_TITLE, meta?.title.orEmpty())
                    .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, meta?.episode.orEmpty())
                    .putString(MediaMetadataCompat.METADATA_KEY_ALBUM_ART_URI, meta?.pic)
                    .putString(MediaMetadataCompat.METADATA_KEY_ART_URI, meta?.pic)
                    .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
                    .build(),
            )
            setPlaybackState(
                PlaybackStateCompat.Builder()
                    .setActions(actions)
                    .setState(state, p.currentPosition.coerceAtLeast(0), if (playing) 1f else 0f)
                    .build(),
            )
        }
        val notification = buildNotification(meta, playing)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(meta: PlaybackMeta?, playing: Boolean): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val contentIntent = launch?.let {
            PendingIntent.getActivity(this, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        fun action(action: String, icon: Int, title: String): NotificationCompat.Action =
            NotificationCompat.Action(
                icon, title,
                PendingIntent.getService(
                    this, action.hashCode(), Intent(this, PlaybackService::class.java).setAction(action),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_play)
            .setContentTitle(meta?.title.orEmpty().ifBlank { "正在播放" })
            .setContentText(meta?.episode.orEmpty())
            .setContentIntent(contentIntent)
            .setLargeIcon(artwork)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(playing)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(action(ACTION_REWIND, android.R.drawable.ic_media_rew, "快退 10 秒"))
            .addAction(
                action(
                    ACTION_TOGGLE,
                    if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                    if (playing) "暂停" else "播放",
                ),
            )
            .addAction(action(ACTION_FORWARD, android.R.drawable.ic_media_ff, "快进 10 秒"))
            .setStyle(
                MediaStyle()
                    .setMediaSession(session?.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2),
            )
            .build()
    }

    /** 后台听：应用在后台且正在播放时持有 CPU / Wi-Fi 唤醒锁，熄屏后音频不断。 */
    private fun updateLocks(p: KernelPlayer) {
        if (backgroundListen && backgroundActive && p.isPlaying) acquireLocks() else releaseLocks()
    }

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = getSystemService(PowerManager::class.java)
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, LOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(WifiManager::class.java)
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, LOCK_TAG).apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        wifiLock = null
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "播放", NotificationManager.IMPORTANCE_LOW).apply {
                description = "正在播放的影片与播放控制"
                setShowBadge(false)
            },
        )
    }

    companion object {
        private const val CHANNEL = "playback"
        private const val NOTIFICATION_ID = 0x504C59
        private const val ACTION_TOGGLE = "com.github.mytv.box.playback.TOGGLE"
        private const val ACTION_REWIND = "com.github.mytv.box.playback.REWIND"
        private const val ACTION_FORWARD = "com.github.mytv.box.playback.FORWARD"
        private const val ACTION_STOP = "com.github.mytv.box.playback.STOP"
        private const val LOCK_TAG = "mybox:backgroundListen"

        @Volatile private var current: PlaybackService? = null
        @Volatile private var pendingPlayer: KernelPlayer? = null
        @Volatile private var pendingMeta: PlaybackMeta? = null
        @Volatile private var pendingListen = false
        @Volatile private var pendingBackground = false

        /** 播放页拿着播放器时调用；服务没起来就现在起来。 */
        fun bind(context: Context, player: KernelPlayer, meta: PlaybackMeta?, backgroundListen: Boolean = false) {
            pendingPlayer = player
            pendingMeta = meta
            pendingListen = backgroundListen
            current?.let {
                it.attach(player)
                it.backgroundListen = backgroundListen
                it.refresh()
            }
            runCatching { ContextCompat.startForegroundService(context, Intent(context, PlaybackService::class.java)) }
        }

        /** 换集、换片或改了后台听开关时更新会话。 */
        fun update(meta: PlaybackMeta?, backgroundListen: Boolean? = null) {
            pendingMeta = meta
            if (backgroundListen != null) pendingListen = backgroundListen
            current?.let {
                it.attach(pendingPlayer)
                if (backgroundListen != null) it.backgroundListen = backgroundListen
                it.refresh()
            }
        }

        /** 播放页进出后台时调用：只有后台听开启且在后台播放时才持唤醒锁。 */
        fun setBackgroundActive(active: Boolean) {
            pendingBackground = active
            current?.let {
                it.backgroundActive = active
                it.refresh()
            }
        }

        /** 离开播放页：通知和前台服务一起收掉。 */
        fun unbind() {
            pendingPlayer = null
            pendingMeta = null
            pendingListen = false
            pendingBackground = false
            current?.let {
                it.stopForeground(STOP_FOREGROUND_REMOVE)
                it.stopSelf()
            }
        }
    }
}
