package com.dcimgallery.raw.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlin.math.roundToInt

@Stable
internal class GalleryVideoPlayback(private val context: Context, private val uri: Uri) {
    var requested by mutableStateOf(false)
        private set
    var ready by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
        private set
    var scrubbing by mutableStateOf(false)
        private set
    var showingScrubPicture by mutableStateOf(false)
        private set
    var frameAvailable by mutableStateOf(false)
        private set
    var duration by mutableIntStateOf(0)
        private set
    var position by mutableIntStateOf(0)
        private set
    var dimensions by mutableStateOf(IntSize.Zero)
        private set

    private val audio = context.getSystemService(AudioManager::class.java)
    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
        .build()
    private val audioFocus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(audioAttributes)
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { if (it < 0) pause() }
        .build()

    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var playWhenReady = false
    private var seekInFlight = false
    private var nextSeek: Int? = null
    private var resumeAfterScrub = false
    private var scrubPosition = 0.0
    private var scrubRevision = 0
    private var clockTime = 0L
    private var clockPosition = 0

    private var view: TextureView? = null

    fun snapshot(): Bitmap? {
        val texture = view?.takeIf { frameAvailable && it.isAvailable && it.width > 0 && it.height > 0 }
            ?: return null
        val scale = (512f / maxOf(texture.width, texture.height)).coerceAtMost(1f)
        return runCatching { texture.getBitmap((texture.width * scale).toInt().coerceAtLeast(1),
            (texture.height * scale).toInt().coerceAtLeast(1)) }.getOrNull()
    }

    fun open(owner: TextureView, texture: SurfaceTexture) {
        releaseNative()
        view = owner
        val target = Surface(texture).also { surface = it }
        val media = MediaPlayer().also { player = it }
        runCatching {
            media.setAudioAttributes(audioAttributes)
            media.setSurface(target)
            media.setOnPreparedListener {
                if (player === it) {
                    duration = it.duration.coerceAtLeast(0)
                    dimensions = IntSize(it.videoWidth, it.videoHeight)
                    ready = true
                    if (playWhenReady) start(it)
                }
            }
            media.setOnVideoSizeChangedListener { owner, width, height ->
                if (player === owner && width > 0 && height > 0) dimensions = IntSize(width, height)
            }
            media.setOnInfoListener { owner, code, _ ->
                if (player === owner && code == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) frameAvailable = true
                false
            }
            media.setOnSeekCompleteListener {
                if (player === it) {
                    seekInFlight = false
                    clockTime = 0
                    sendPendingSeek(it)
                    resumeWhenSeekFinishes(it)
                    finishScrubPresentation(it)
                }
            }
            media.setOnCompletionListener {
                if (player === it) {
                    playing = false
                    playWhenReady = false
                    if (!scrubbing && !seekInFlight) position = duration
                    audio?.abandonAudioFocusRequest(audioFocus)
                }
            }
            media.setOnErrorListener { owner, _, _ ->
                if (player === owner) markFailed()
                true
            }
            media.setDataSource(context, uri)
            media.prepareAsync()
        }.onFailure { markFailed() }
    }

    fun toggle() {
        if (scrubbing) return
        if (playing) {
            pause()
        } else {
            playWhenReady = true
            failed = false
            requested = true
            player?.takeIf { ready }?.let(::start)
        }
    }

    private fun start(media: MediaPlayer) {
        if (audio?.requestAudioFocus(audioFocus) == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
            playWhenReady = false
            return
        }
        runCatching {
            if (duration > 0 && position >= duration) seek(0)
            media.start()
            clockTime = 0
            playing = true
        }.onFailure { markFailed() }
    }

    fun pause() {
        playWhenReady = false
        resumeAfterScrub = false
        pausePlayer()
        audio?.abandonAudioFocusRequest(audioFocus)
    }

    private fun pausePlayer() {
        if (playing) player?.let { media ->
            runCatching {
                media.pause()
                if (!seekInFlight) position = media.currentPosition.coerceIn(0, duration)
            }
        }
        playing = false
        clockTime = 0
    }

    fun scrollScrubBy(delta: Float, pixelsPerMs: Float): Float {
        if (!ready || delta == 0f) return 0f
        if (!scrubbing) {
            resumeAfterScrub = playing || resumeAfterScrub
            pausePlayer()
            nextSeek = null
            scrubPosition = position.toDouble()
            scrubRevision++
            scrubbing = true
            showingScrubPicture = true
        }
        val previous = scrubPosition
        scrubPosition = (previous - delta / pixelsPerMs).coerceIn(0.0, duration.toDouble())
        position = scrubPosition.roundToInt()
        return ((previous - scrubPosition) * pixelsPerMs).toFloat()
    }

    fun endScrub() {
        if (!scrubbing) return
        scrubbing = false
        val media = player ?: return
        // The timeline handles picture updates in motion. Submit just the final exact seek.
        seek(position)
        resumeWhenSeekFinishes(media)
        finishScrubPresentation(media)
    }

    private fun finishScrubPresentation(media: MediaPlayer) {
        if (!showingScrubPicture || scrubbing || seekInFlight) return
        val texture = view
        if (texture == null) {
            showingScrubPicture = false
            return
        }
        val revision = scrubRevision
        // The matching decoder frame can arrive just after the seek-complete callback.
        texture.postOnAnimation {
            texture.postOnAnimation {
                if (player === media && scrubRevision == revision && !scrubbing && !seekInFlight) {
                    showingScrubPicture = false
                }
            }
        }
    }

    private fun resumeWhenSeekFinishes(media: MediaPlayer) {
        if (scrubbing || seekInFlight || !resumeAfterScrub) return
        resumeAfterScrub = false
        if (position < duration) start(media) else audio?.abandonAudioFocusRequest(audioFocus)
    }

    fun seek(target: Int) {
        val media = player?.takeIf { ready } ?: return
        position = target.coerceIn(0, duration)
        if (scrubbing) {
            scrubPosition = position.toDouble()
            return
        }
        nextSeek = position
        sendPendingSeek(media)
    }

    // Native seeks are asynchronous. Always keep the newest drag target while the decoder is busy.
    private fun sendPendingSeek(media: MediaPlayer) {
        val target = nextSeek ?: return
        if (seekInFlight) return
        nextSeek = null
        seekInFlight = true
        runCatching { media.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST) }
            .onFailure { seekInFlight = false }
    }

    fun advanceClock() {
        if (!playing || seekInFlight || scrubbing) return
        val now = SystemClock.uptimeMillis()
        if (clockTime == 0L || now - clockTime >= 80L) {
            val time = player?.let { runCatching { it.currentPosition }.getOrNull() } ?: return
            clockPosition = time
            clockTime = now
        }
        position = (clockPosition + (now - clockTime)).coerceIn(0, duration.toLong()).toInt()
    }

    private fun markFailed() {
        close()
        failed = true
    }

    fun close() {
        pause()
        releaseNative()
        requested = false
        ready = false
        position = 0
        duration = 0
        dimensions = IntSize.Zero
        scrubbing = false
        showingScrubPicture = false
        seekInFlight = false
        nextSeek = null
    }

    private fun releaseNative() {
        val old = player
        player = null
        old?.release()
        surface?.release()
        surface = null
        view = null
        frameAvailable = false
    }
}

@Composable
internal fun GalleryVideoSurface(playback: GalleryVideoPlayback, posterRatio: Float?, modifier: Modifier = Modifier) {
    if (!playback.requested) return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(playback, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) playback.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            playback.close()
        }
    }
    LaunchedEffect(playback, playback.playing) {
        while (playback.playing) {
            withFrameNanos { }
            playback.advanceClock()
        }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val size = playback.dimensions
        val ratio = posterRatio ?: size.takeIf { it.width > 0 && it.height > 0 }
            ?.let { it.width.toFloat() / it.height } ?: 1f
        val width = minOf(maxWidth, maxHeight * ratio)
        AndroidView(
            modifier = Modifier.size(width, width / ratio),
            factory = { context ->
                TextureView(context).apply {
                    isOpaque = false
                    isFocusable = false
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            playback.open(this@apply, texture)
                        }
                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            playback.close()
                            return true
                        }
                    }
                }
            },
        )
    }
}

@Composable
internal fun VideoPlayButton(playback: GalleryVideoPlayback, onToggle: () -> Unit,
    fill: Color, ink: Color, modifier: Modifier = Modifier) {
    if (playback.playing || playback.showingScrubPicture || (playback.requested && !playback.ready)) return
    Box(modifier.size(58.dp).studioPressable(onClick = onToggle).galleryGlass(fill, backdrop = null),
        contentAlignment = Alignment.Center) {
        StudioIcon(StudioSymbol.Play, Modifier.size(25.dp),
            label = if (playback.failed) "重试播放视频" else "播放视频", tint = ink)
    }
}
