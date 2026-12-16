package com.github.mytv.box.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.github.mytv.box.data.PlaybackKernel

// ---------------------------------------------------------------------------------------------
// 播放内核的最小控制面：Media3 ExoPlayer 与 FSPlayer（libfsplayer.so 走运行组件在线下发）各一套实现。
// 界面（PlayerScreen、PlaybackState、轨道面板）只认这个接口，切换内核时重建实现、按原位置重新起播。
// ---------------------------------------------------------------------------------------------

/** 内核事件。位置、时长由界面每 250 ms 轮询，这里只推状态变化。 */
interface KernelListener {
    fun onError(message: String, behindLiveWindow: Boolean = false) = Unit
    fun onPlaybackStateChanged(state: Int) = Unit
    fun onIsPlayingChanged(isPlaying: Boolean) = Unit
}

interface KernelPlayer {
    val isPlaying: Boolean
    val playWhenReady: Boolean
    val playbackState: Int
    val currentPosition: Long
    val duration: Long
    val bufferedPosition: Long
    val isLive: Boolean
    val speed: Float
    val videoSize: VideoSize
    val videoFormat: Format?
    val audioFormat: Format?
    val tracks: Tracks
    val trackSelection: TrackSelectionParameters

    /** 只有 Media3 才有；媒体会话、画中画监听和调试浮层用。 */
    val exoPlayer: ExoPlayer? get() = null

    fun addListener(listener: KernelListener)
    fun removeListener(listener: KernelListener)
    fun open(media: PlayableMedia, keepPosition: Boolean = false)
    fun play()
    fun pause()
    fun prepare()
    fun stop()
    fun seekTo(positionMs: Long)
    fun seekToDefaultPosition()
    fun setPlaybackSpeed(speed: Float)
    fun setSubtitleDelayMs(delayMs: Long)
    /** 后台听：关掉视频轨只解码音频，回到前台再恢复。 */
    fun setAudioOnly(enabled: Boolean)
    fun selectTrack(option: TrackOption)
    fun selectAutomatic(type: Int)
    fun disableText()
    fun release()
}

/** Media3 ExoPlayer 的内核实现（原 PlayerEngine 的包装）。 */
class Media3KernelPlayer(
    private val engine: PlayerEngine?,
    private val p: Player,
) : KernelPlayer {

    override val isPlaying: Boolean get() = p.isPlaying
    override val playWhenReady: Boolean get() = p.playWhenReady
    override val playbackState: Int get() = p.playbackState
    override val currentPosition: Long get() = p.currentPosition
    override val duration: Long get() = p.duration
    override val bufferedPosition: Long get() = p.bufferedPosition
    override val isLive: Boolean get() = p.isCurrentMediaItemLive
    override val speed: Float get() = p.playbackParameters.speed
    override val videoSize: VideoSize get() = p.videoSize
    override val videoFormat: Format?
        get() = runCatching { (p as? ExoPlayer)?.videoFormat }.getOrNull()
    override val audioFormat: Format?
        get() = runCatching { (p as? ExoPlayer)?.audioFormat }.getOrNull()
    override val tracks: Tracks get() = p.currentTracks
    override val trackSelection: TrackSelectionParameters get() = p.trackSelectionParameters
    override val exoPlayer: ExoPlayer? get() = p as? ExoPlayer

    private val listeners = mutableMapOf<KernelListener, Player.Listener>()

    override fun addListener(listener: KernelListener) {
        if (listener in listeners) return
        val proxy = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                listener.onError(
                    playbackErrorMessage(error),
                    behindLiveWindow = error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) = listener.onPlaybackStateChanged(playbackState)

            override fun onIsPlayingChanged(isPlaying: Boolean) = listener.onIsPlayingChanged(isPlaying)
        }
        listeners[listener] = proxy
        p.addListener(proxy)
    }

    override fun removeListener(listener: KernelListener) {
        listeners.remove(listener)?.let(p::removeListener)
    }

    override fun open(media: PlayableMedia, keepPosition: Boolean) {
        engine?.open(media, keepPosition) ?: error("Media3 内核没有绑定 PlayerEngine")
    }

    override fun play() = p.play()
    override fun pause() = p.pause()
    override fun prepare() = p.prepare()
    override fun stop() = p.stop()
    override fun seekTo(positionMs: Long) = p.seekTo(positionMs)
    override fun seekToDefaultPosition() = p.seekToDefaultPosition()
    override fun setPlaybackSpeed(speed: Float) = p.setPlaybackSpeed(speed)
    override fun setSubtitleDelayMs(delayMs: Long) { engine?.subtitleDelay?.delayMs = delayMs }

    override fun setAudioOnly(enabled: Boolean) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled)
            .build()
    }

    override fun selectTrack(option: TrackOption) {
        val type = option.group.type
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(option.group.mediaTrackGroup, option.index))
            .build()
    }

    override fun selectAutomatic(type: Int) {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(type, false)
            .clearOverridesOfType(type)
            .build()
    }

    override fun disableText() {
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
    }

    override fun release() {
        listeners.keys.toList().forEach(::removeListener)
        engine?.release()
    }
}
