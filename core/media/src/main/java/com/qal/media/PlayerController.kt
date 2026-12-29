package com.qal.media

import android.content.Context
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.SeekParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.qal.model.Caption
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

/**
 * A thin, lifecycle-aware wrapper over ExoPlayer.
 *
 * Responsibilities that belong here rather than in a composable:
 *
 * * play / pause / scrub, with the position exposed as a flow the overlay can
 *   sample without re-rendering the whole screen on every frame;
 * * frame-accurate seeking (paused, [SeekParameters.EXACT]) for the editor's
 *   "nudge one frame" behaviour;
 * * looping a single caption, which is a position rule, not a media-source hack,
 *   so it survives scrubbing and seeking;
 * * audio focus and becoming-noisy handling, so a phone call pauses the clip;
 * * releasing the player when the screen goes away.
 */
@UnstableApi
class PlayerController(
    context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    private val player: ExoPlayer = ExoPlayer.Builder(context)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .build()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _videoSize = MutableStateFlow(Pair(0, 0))
    val videoSize: StateFlow<Pair<Int, Int>> = _videoSize.asStateFlow()

    private val _loopCaption = MutableStateFlow<Caption?>(null)
    val loopCaption: StateFlow<Caption?> = _loopCaption.asStateFlow()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    /** The ExoPlayer instance, for `PlayerView` to attach to. */
    val exoPlayer: ExoPlayer get() = player

    private var positionJob: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                _isReady.value = playbackState == Player.STATE_READY
                _durationMs.value = if (player.duration > 0) player.duration else 0L
            }

            override fun onVideoSizeChanged(size: VideoSize) {
                _videoSize.value = size.width to size.height
            }
        })
        startPositionPolling()
    }

    fun setMedia(path: String) {
        val uri = when {
            path.startsWith("file://") || path.startsWith("content://") -> Uri.parse(path)
            else -> Uri.fromFile(File(path))
        }
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = false
    }

    fun play() {
        player.playWhenReady = true
    }

    fun pause() {
        player.playWhenReady = false
    }

    fun toggle() {
        player.playWhenReady = !player.playWhenReady
    }

    /** Scrubbing: fast, approximate, and it keeps playing if it was playing. */
    fun seekTo(ms: Long) {
        val target = ms.coerceIn(0, if (player.duration > 0) player.duration else ms)
        player.seekParameters = SeekParameters.PREVIOUS_SYNC
        player.seekTo(target)
    }

    /**
     * Frame-accurate seek. Pauses first, because exact seeking on a playing player
     * can land on a keyframe; resumes afterwards if it was playing.
     */
    fun seekToFrame(ms: Long) {
        val wasPlaying = player.isPlaying
        val target = ms.coerceIn(0, if (player.duration > 0) player.duration else ms)
        if (wasPlaying) player.pause()
        player.seekParameters = SeekParameters.EXACT
        player.seekTo(target)
        if (wasPlaying) player.play()
    }

    /** Nudge by a single frame at [fps], the editor's fine adjustment. */
    fun nudgeFrame(forward: Boolean, fps: Int = 30) {
        val step = (1000.0 / fps).toLong().coerceAtLeast(1L)
        seekToFrame(_positionMs.value + if (forward) step else -step)
    }

    fun setLoopCaption(caption: Caption?) {
        _loopCaption.value = caption
    }

    /** Pauses without touching the position; used when the app backgrounds. */
    fun pauseForBackground() {
        player.playWhenReady = false
    }

    fun release() {
        positionJob?.cancel()
        player.release()
        scope.cancel()
    }

    private fun startPositionPolling() {
        positionJob = scope.launch {
            while (isActive) {
                val position = if (player.currentPosition > 0) player.currentPosition else 0L
                _positionMs.value = position
                _loopCaption.value?.let { caption ->
                    if (player.isPlaying && position >= caption.endMs) {
                        player.seekTo(caption.startMs)
                    }
                }
                delay(POSITION_POLL_MS)
            }
        }
    }

    private companion object {
        const val POSITION_POLL_MS = 16L
    }
}

/** Creates a controller bound to a screen's lifecycle and scope. */
class PlayerControllerFactory @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun create(): PlayerController = PlayerController(context)
}
