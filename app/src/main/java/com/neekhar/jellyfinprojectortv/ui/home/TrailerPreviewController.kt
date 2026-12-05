package com.neekhar.jellyfinprojectortv.ui.home

import android.graphics.Matrix
import android.view.TextureView
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem as ExoMediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.trailer.ResolvedTrailerStream
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerResolver
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import java.net.URI
import java.util.concurrent.atomic.AtomicReference

internal const val TRAILER_HOVER_DELAY_MS = 5_000L
private const val TRAILER_PREVIEW_VOLUME = 0.32f

/**
 * Identifies which focused UI surface (Hero slide or a specific rail card) is eligible for
 * 5-second dwell inline trailer preview.
 */
data class TrailerFocusTarget(
    val slotKey: String,
    val item: MediaItem,
)

@Stable
class TrailerPreviewController internal constructor(
    val player: ExoPlayer,
    private val activeUserAgentRef: AtomicReference<String?>,
) {
    var activeSlotKey by mutableStateOf<String?>(null)
        internal set
    var firstFrameRendered by mutableStateOf(false)
        internal set
    var videoWidth by mutableIntStateOf(0)
        internal set
    var videoHeight by mutableIntStateOf(0)
        internal set

    fun isPlayingFor(slotKey: String): Boolean =
        activeSlotKey == slotKey && firstFrameRendered

    fun isPreparingOrPlayingFor(slotKey: String): Boolean =
        activeSlotKey == slotKey

    fun startStream(slotKey: String, stream: ResolvedTrailerStream) {
        activeUserAgentRef.set(stream.userAgent)
        firstFrameRendered = false
        videoWidth = 0
        videoHeight = 0
        activeSlotKey = slotKey

        val mediaItemBuilder = ExoMediaItem.Builder().setUri(stream.url)
        if (stream.isHls) {
            mediaItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        player.stop()
        player.clearMediaItems()
        player.volume = TRAILER_PREVIEW_VOLUME
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setMediaItem(mediaItemBuilder.build())
        player.prepare()
        player.playWhenReady = true
    }

    fun stop() {
        activeSlotKey = null
        firstFrameRendered = false
        videoWidth = 0
        videoHeight = 0
        activeUserAgentRef.set(null)
        runCatching {
            player.playWhenReady = false
            player.stop()
            player.clearMediaItems()
        }
    }

    internal fun release() {
        stop()
        runCatching { player.release() }
    }
}

/**
 * Single shared lightweight ExoPlayer for Home screen inline trailer previews (Hero & Rail cards).
 * Automatically stops & releases on screen disposal, lifecycle pause/stop, or focus movement.
 */
@OptIn(UnstableApi::class)
@Composable
fun rememberTrailerPreviewController(
    trailerResolver: TrailerResolver,
    jellyfinApi: JellyfinApiClient,
    okHttpClient: OkHttpClient,
    focusedTarget: TrailerFocusTarget?,
    knownItems: List<MediaItem>,
    enabled: Boolean,
): TrailerPreviewController {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeUserAgentRef = remember { AtomicReference<String?>(null) }

    val controller = remember(context, okHttpClient, jellyfinApi) {
        val previewOkHttp = okHttpClient.newBuilder()
            .addInterceptor { chain ->
                val orig = chain.request()
                val ua = activeUserAgentRef.get()
                val builder = orig.newBuilder()
                if (!ua.isNullOrBlank()) {
                    builder.header("User-Agent", ua)
                } else {
                    val jfHost = runCatching { URI(jellyfinApi.currentSession.serverUrl).host }.getOrNull()
                    if (!jfHost.isNullOrBlank() && orig.url.host.equals(jfHost, ignoreCase = true)) {
                        builder.header("Authorization", jellyfinApi.buildAuthHeader())
                    }
                }
                chain.proceed(builder.build())
            }
            .build()

        val httpFactory = OkHttpDataSource.Factory(previewOkHttp)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_500,
                /* maxBufferMs = */ 8_000,
                /* bufferForPlaybackMs = */ 1_000,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val exo = ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setAudioAttributes(audioAttrs, false)
            .build()
            .apply {
                volume = TRAILER_PREVIEW_VOLUME
                repeatMode = Player.REPEAT_MODE_OFF
            }

        TrailerPreviewController(
            player = exo,
            activeUserAgentRef = activeUserAgentRef,
        )
    }

    // Player event listener: crossfade only after first real video frame renders; stop cleanly on end/error
    DisposableEffect(controller) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (controller.activeSlotKey != null) {
                    controller.firstFrameRendered = true
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    controller.videoWidth = videoSize.width
                    controller.videoHeight = videoSize.height
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    controller.stop()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                // Silent graceful degradation back to crisp backdrop artwork
                controller.stop()
            }
        }
        controller.player.addListener(listener)
        onDispose {
            controller.player.removeListener(listener)
            controller.release()
        }
    }

    // Lifecycle safety: immediately stop trailer audio/video when activity pauses or stops
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                controller.stop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // 5-second continuous hover trigger; instant stop whenever focus moves or trailers are disabled
    LaunchedEffect(enabled, focusedTarget?.slotKey, focusedTarget?.item?.id) {
        controller.stop()
        if (!enabled || focusedTarget == null) return@LaunchedEffect

        delay(TRAILER_HOVER_DELAY_MS)

        val stream = trailerResolver.resolveTrailer(
            item = focusedTarget.item,
            knownItems = knownItems,
        ) ?: return@LaunchedEffect

        controller.startStream(
            slotKey = focusedTarget.slotKey,
            stream = stream,
        )
    }

    return controller
}

/**
 * Hardware-accelerated TextureView surface that clips cleanly inside rounded Compose cards,
 * center-crops widescreen video without distortion, and never steals D-pad focus.
 */
@Composable
fun TrailerPreviewSurface(
    controller: TrailerPreviewController,
    slotKey: String,
    showBadge: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val isAttached = controller.isPreparingOrPlayingFor(slotKey)
    val isVisible = controller.isPlayingFor(slotKey)

    if (!isAttached) return

    Box(modifier = modifier.fillMaxSize()) {
        val textureViewRef = remember { mutableStateOf<TextureView?>(null) }
        val vidW = controller.videoWidth
        val vidH = controller.videoHeight
        val videoAlpha by animateFloatAsState(
            targetValue = if (isVisible) 1f else 0f,
            animationSpec = tween(durationMillis = 320),
            label = "trailerVideoAlpha",
        )

        DisposableEffect(controller.player, slotKey) {
            onDispose {
                textureViewRef.value?.let { tv ->
                    runCatching { controller.player.clearVideoTextureView(tv) }
                }
                textureViewRef.value = null
            }
        }

        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    isFocusable = false
                    isFocusableInTouchMode = false
                    isOpaque = false
                    alpha = 0f
                    addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                        applyCenterCropMatrix(
                            textureView = this,
                            viewWidth = v.width,
                            viewHeight = v.height,
                            videoWidth = controller.videoWidth,
                            videoHeight = controller.videoHeight,
                        )
                    }
                    textureViewRef.value = this
                    controller.player.setVideoTextureView(this)
                }
            },
            update = { tv ->
                textureViewRef.value = tv
                tv.alpha = videoAlpha
                applyCenterCropMatrix(tv, tv.width, tv.height, vidW, vidH)
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (showBadge) {
            AnimatedVisibility(
                visible = isVisible,
                enter = fadeIn(animationSpec = tween(260)),
                exit = fadeOut(animationSpec = tween(180)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xB8000000))
                        .border(1.dp, TvColors.accent.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = null,
                        tint = TvColors.accent,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "TRAILER",
                        color = TvColors.text,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.8.sp,
                    )
                }
            }
        }
    }
}

private fun applyCenterCropMatrix(
    textureView: TextureView,
    viewWidth: Int,
    viewHeight: Int,
    videoWidth: Int,
    videoHeight: Int,
) {
    if (viewWidth <= 0 || viewHeight <= 0 || videoWidth <= 0 || videoHeight <= 0) return
    val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
    val videoAspect = videoWidth.toFloat() / videoHeight.toFloat()
    val scaleX: Float
    val scaleY: Float
    if (videoAspect > viewAspect) {
        scaleX = videoAspect / viewAspect
        scaleY = 1f
    } else {
        scaleX = 1f
        scaleY = viewAspect / videoAspect
    }
    val matrix = Matrix()
    matrix.setScale(scaleX, scaleY, viewWidth / 2f, viewHeight / 2f)
    textureView.setTransform(matrix)
}
