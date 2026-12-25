package com.neekhar.jellyfinprojectortv.ui.home

import android.content.Context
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
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import com.neekhar.jellyfinprojectortv.data.jellyfin.JellyfinApiClient
import com.neekhar.jellyfinprojectortv.data.jellyfin.MediaItem
import com.neekhar.jellyfinprojectortv.data.trailer.ChunkedRangeDataSource
import com.neekhar.jellyfinprojectortv.data.trailer.ResolvedTrailerStream
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerLog
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerResolver
import com.neekhar.jellyfinprojectortv.data.trailer.TrailerSource
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.net.URI
import java.util.concurrent.atomic.AtomicReference

internal const val TRAILER_HOVER_DELAY_MS = 3_500L
/** Comfortable preview level for projector speakers (full-screen playback is unaffected). */
internal const val TRAILER_AUDIBLE_VOLUME = 0.35f
/** Hover previews start with sound; Menu / M / Info / Mute toggles it. */
internal const val TRAILER_DEFAULT_MUTED = false
private const val TRAILER_MAX_BUFFER_BYTES = 8 * 1024 * 1024 // 8 MB RAM cap for 1.78 GB projector
/** If no video frame appears within this window the stream is treated as failed and the next fallback starts. */
internal const val TRAILER_FIRST_FRAME_TIMEOUT_MS = 12_000L

/**
 * Decides whether a playback failure should advance to the next fallback stream.
 * Failures before the first frame always fall back. Once a real trailer is on screen, a mid-play
 * failure (typically YouTube's PO-token 403 after a few MB) just ends the preview quietly instead of
 * jumping into an unrelated movie clip.
 */
internal fun shouldAdvanceTrailerFallback(stream: ResolvedTrailerStream, afterFirstFrame: Boolean): Boolean =
    !afterFirstFrame || stream.isClipFallback

/** A stream that failed while previewing, with enough context to pick the next step. */
internal data class TrailerStreamFailure(
    val slotKey: String,
    val item: MediaItem,
    val stream: ResolvedTrailerStream,
    val afterFirstFrame: Boolean,
    val positionMs: Long,
)

/** Log-safe one-line summary of an ExoPlayer error, including the HTTP status for bad responses. */
@OptIn(UnstableApi::class)
internal fun describePlaybackError(error: PlaybackException): String = buildString {
    append(error.errorCodeName).append(" (").append(error.errorCode).append(")")
    var cause: Throwable? = error.cause
    var depth = 0
    while (cause != null && depth < 4) {
        if (cause is HttpDataSource.InvalidResponseCodeException) {
            append(" HTTP ").append(cause.responseCode)
            cause.dataSpec.uri.host?.let { append(" host=").append(it) }
        } else {
            append(" <- ").append(cause.javaClass.simpleName)
            cause.message?.take(160)?.let { append(": ").append(it) }
        }
        cause = cause.cause
        depth++
    }
}
/**
 * Identifies which focused UI surface (Hero item / focused rail card) is eligible for
 * 3.5-second dwell inline Hero preview playback.
 */
@Immutable
data class TrailerFocusTarget(
    val slotKey: String,
    val item: MediaItem,
    /** True when the focused rail card expands to 16:9 and hosts the video itself (Hero keeps its backdrop). */
    val hostInCard: Boolean = false,
)

@OptIn(UnstableApi::class)
@Stable
class TrailerPreviewController internal constructor(
    private val context: Context,
    private val jellyfinApi: JellyfinApiClient,
    private val baseOkHttpClient: OkHttpClient,
    private val activeUserAgentRef: AtomicReference<String?>,
) {
    private var exoPlayer: ExoPlayer? = null
    private var mediaSourceFactory: DefaultMediaSourceFactory? = null
    private var boundTextureView: TextureView? = null
    private var playerListener: Player.Listener? = null
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Invoked on the main thread when the active stream fails. */
    internal var onStreamFailed: ((TrailerStreamFailure) -> Unit)? = null

    var activeItem by mutableStateOf<MediaItem?>(null)
        internal set
    var activeHostInCard by mutableStateOf(false)
        internal set

    var activeSlotKey by mutableStateOf<String?>(null)
        internal set
    var activeStream by mutableStateOf<ResolvedTrailerStream?>(null)
        internal set
    var firstFrameRendered by mutableStateOf(false)
        internal set
    var videoWidth by mutableIntStateOf(0)
        internal set
    var videoHeight by mutableIntStateOf(0)
        internal set
    var isMuted by mutableStateOf(TRAILER_DEFAULT_MUTED)
        internal set
    var playbackSessionId by mutableIntStateOf(0)
        internal set

    fun isPlayingFor(slotKey: String): Boolean =
        activeSlotKey == slotKey && firstFrameRendered

    fun isPreparingOrPlayingFor(slotKey: String): Boolean =
        activeSlotKey == slotKey

    fun toggleMute() {
        isMuted = !isMuted
        exoPlayer?.let { applyAudioState(it) }
    }

    /**
     * While muted the audio track is disabled entirely, so the Cortex-A53 never spends CPU on
     * FFmpeg EAC3/DTS decoding for a silent preview.
     */
    private fun applyAudioState(exo: ExoPlayer) {
        exo.volume = if (isMuted) 0f else TRAILER_AUDIBLE_VOLUME
        exo.trackSelectionParameters = exo.trackSelectionParameters
            .buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, isMuted)
            .build()
    }

    private fun ensurePlayer(): ExoPlayer {
        exoPlayer?.let { return it }

        val previewOkHttp = baseOkHttpClient.newBuilder()
            .cache(null)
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
        // googlevideo.com rejects ExoPlayer's open-ended `Range: bytes=0-` with HTTP 403; split into bounded ranges.
        val chunkedHttpFactory = ChunkedRangeDataSource.Factory(httpFactory)
        val dataSourceFactory = DefaultDataSource.Factory(context, chunkedHttpFactory)
        val msFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 2_000,
                /* maxBufferMs = */ 6_000,
                /* bufferForPlaybackMs = */ 800,
                /* bufferForPlaybackAfterRebufferMs = */ 1_200,
            )
            .setTargetBufferBytes(TRAILER_MAX_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (activeSlotKey != null && !firstFrameRendered) {
                    firstFrameRendered = true
                    TrailerLog.d("first frame slot=$activeSlotKey ${activeStream?.describe().orEmpty()}")
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoWidth = videoSize.width
                    videoHeight = videoSize.height
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    TrailerLog.d("ended slot=$activeSlotKey")
                    stop()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                val stream = activeStream
                val item = activeItem
                val slot = activeSlotKey
                val afterFirstFrame = firstFrameRendered
                val positionMs = exoPlayer?.currentPosition ?: 0L
                TrailerLog.w(
                    "player error slot=$slot afterFirstFrame=$afterFirstFrame pos=${positionMs}ms " +
                        "${stream?.describe().orEmpty()}: ${describePlaybackError(error)}",
                    error,
                )
                stop()
                if (stream != null && item != null && slot != null) {
                    onStreamFailed?.invoke(
                        TrailerStreamFailure(
                            slotKey = slot,
                            item = item,
                            stream = stream,
                            afterFirstFrame = afterFirstFrame,
                            positionMs = positionMs,
                        ),
                    )
                }
            }
        }

        // FFmpeg extension decodes AC3/EAC3/DTS/TrueHD (no hardware decoder on the Lumio Arc 7);
        // decoder fallback lets a busy hardware video decoder fall back instead of erroring.
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)

        val exo = ExoPlayer.Builder(context, renderersFactory)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(msFactory)
            .setAudioAttributes(audioAttrs, false)
            .build()
            .apply {
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(listener)
            }
        applyAudioState(exo)

        mediaSourceFactory = msFactory
        playerListener = listener
        exoPlayer = exo
        boundTextureView?.let { tv ->
            runCatching { exo.setVideoTextureView(tv) }
        }
        return exo
    }

    internal fun attachTextureView(textureView: TextureView) {
        boundTextureView = textureView
        exoPlayer?.let { exo ->
            runCatching { exo.setVideoTextureView(textureView) }
        }
    }

    internal fun detachTextureView(textureView: TextureView) {
        if (boundTextureView === textureView) {
            boundTextureView = null
        }
        exoPlayer?.let { exo ->
            runCatching { exo.clearVideoTextureView(textureView) }
        }
    }

    fun startStream(
        slotKey: String,
        stream: ResolvedTrailerStream,
        item: MediaItem,
        hostInCard: Boolean = false,
    ) {
        val player = ensurePlayer()
        val msFactory = mediaSourceFactory ?: return

        stopServerTranscode(activeStream)
        activeUserAgentRef.set(stream.userAgent)
        firstFrameRendered = false
        videoWidth = 0
        videoHeight = 0
        activeStream = stream
        activeItem = item
        activeHostInCard = hostInCard
        activeSlotKey = slotKey
        playbackSessionId++
        TrailerLog.d("start slot=$slotKey host=${if (hostInCard) "card" else "hero"} ${stream.describe()}")

        val videoItemBuilder = ExoMediaItem.Builder().setUri(stream.url)
        if (stream.isHls) {
            videoItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        val videoSource = msFactory.createMediaSource(videoItemBuilder.build())
        val finalSource = if (!stream.audioUrl.isNullOrBlank()) {
            val audioSource = msFactory.createMediaSource(ExoMediaItem.fromUri(stream.audioUrl))
            MergingMediaSource(true, videoSource, audioSource)
        } else {
            videoSource
        }

        player.stop()
        player.clearMediaItems()
        applyAudioState(player)
        player.repeatMode = Player.REPEAT_MODE_OFF
        if (stream.startPositionMs > 0L) {
            player.setMediaSource(finalSource, stream.startPositionMs)
        } else {
            player.setMediaSource(finalSource)
        }
        player.prepare()
        player.playWhenReady = true
    }

    /** Treats a stream that never produced a frame as failed (stalled CDN, silent decoder hang). */
    internal fun onFirstFrameTimeout(sessionId: Int) {
        if (sessionId != playbackSessionId || firstFrameRendered) return
        val stream = activeStream ?: return
        val item = activeItem ?: return
        val slot = activeSlotKey ?: return
        TrailerLog.w(
            "no first frame after ${TRAILER_FIRST_FRAME_TIMEOUT_MS}ms slot=$slot ${stream.describe()} " +
                "state=${exoPlayer?.playbackState}",
        )
        stop()
        onStreamFailed?.invoke(
            TrailerStreamFailure(slotKey = slot, item = item, stream = stream, afterFirstFrame = false, positionMs = 0L),
        )
    }

    private fun stopServerTranscode(stream: ResolvedTrailerStream?) {
        val psid = stream?.playSessionId?.takeIf { it.isNotBlank() } ?: return
        ioScope.launch {
            runCatching { jellyfinApi.stopActiveEncodings(psid) }
                .onFailure { TrailerLog.w("stopActiveEncodings failed for preview", it) }
        }
    }

    fun stop() {
        stopServerTranscode(activeStream)
        activeSlotKey = null
        activeStream = null
        activeItem = null
        activeHostInCard = false
        firstFrameRendered = false
        videoWidth = 0
        videoHeight = 0
        activeUserAgentRef.set(null)
        exoPlayer?.let { exo ->
            runCatching {
                exo.playWhenReady = false
                exo.stop()
                exo.clearMediaItems()
            }
        }
    }

    /**
     * Stops playback and fully releases ExoPlayer + MediaCodec decoders so RAM stays lean
     * whenever the user starts full-screen playback, navigates away, or backgrounds the app.
     */
    fun release() {
        stop()
        val exo = exoPlayer
        val listener = playerListener
        exoPlayer = null
        playerListener = null
        mediaSourceFactory = null
        if (exo != null) {
            runCatching {
                boundTextureView?.let { exo.clearVideoTextureView(it) }
                if (listener != null) exo.removeListener(listener)
                exo.release()
            }
        }
    }
}

/**
 * Single shared lightweight lazy ExoPlayer for the Home Hero Stage hover trailer/preview.
 * Debounces 3.5s, plays with sound at a low volume (toggleable), auto-stops preview clips after 25s,
 * and releases decoders cleanly on pause/stop/disposal so 1.78 GB devices never leak RAM.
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
        TrailerPreviewController(
            context = context.applicationContext,
            jellyfinApi = jellyfinApi,
            baseOkHttpClient = okHttpClient,
            activeUserAgentRef = activeUserAgentRef,
        )
    }

    DisposableEffect(controller) {
        onDispose {
            controller.release()
        }
    }

    // Lifecycle safety: stop immediately on ON_PAUSE and release decoders on ON_STOP
    DisposableEffect(lifecycleOwner, controller) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> controller.stop()
                Lifecycle.Event.ON_STOP -> controller.release()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Auto-stop media preview clips cleanly after maxDurationMs (e.g. 25s) once video starts rendering
    val maxDurMs = controller.activeStream?.maxDurationMs
    LaunchedEffect(controller.playbackSessionId, controller.firstFrameRendered, maxDurMs) {
        if (controller.firstFrameRendered && maxDurMs != null && maxDurMs > 0L) {
            delay(maxDurMs)
            controller.stop()
        }
    }

    // Fallback chain on player errors: YouTube/remote/local -> direct Jellyfin clip -> HLS clip.
    val currentTarget by rememberUpdatedState(focusedTarget)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentKnownItems by rememberUpdatedState(knownItems)
    val fallbackScope = rememberCoroutineScope()
    DisposableEffect(controller, trailerResolver) {
        controller.onStreamFailed = { failure ->
            fallbackScope.launch {
                val failed = failure.stream
                val isYouTube = failed.source == TrailerSource.YOUTUBE_INNERTUBE
                val next = when {
                    // YouTube cut the stream mid-trailer (PO-token byte budget): resume with fresh URLs.
                    isYouTube && failure.afterFirstFrame ->
                        trailerResolver.refreshYouTubeStream(failed, resumeAtMs = failure.positionMs)
                    shouldAdvanceTrailerFallback(failed, failure.afterFirstFrame) ->
                        trailerResolver.resolveFallback(failure.item, failed, currentKnownItems)
                    else -> null
                }
                val target = currentTarget
                if (next != null && currentEnabled && target != null &&
                    target.slotKey == failure.slotKey && controller.activeSlotKey == null
                ) {
                    controller.startStream(
                        slotKey = failure.slotKey,
                        stream = next,
                        item = failure.item,
                        hostInCard = target.hostInCard,
                    )
                } else if (next == null) {
                    TrailerLog.d("preview for slot=${failure.slotKey} ended; keeping backdrop")
                }
            }
        }
        onDispose { controller.onStreamFailed = null }
    }

    // First-frame watchdog: a stream that never renders counts as failed and advances the fallback chain
    LaunchedEffect(controller.playbackSessionId, controller.activeSlotKey) {
        if (controller.activeSlotKey == null) return@LaunchedEffect
        val session = controller.playbackSessionId
        delay(TRAILER_FIRST_FRAME_TIMEOUT_MS)
        controller.onFirstFrameTimeout(session)
    }

    // 3.5-second debounced hover trigger; cancelled immediately on any D-pad move or screen change
    LaunchedEffect(enabled, focusedTarget?.slotKey, focusedTarget?.item?.id) {
        controller.stop()
        if (!enabled || focusedTarget == null) return@LaunchedEffect

        delay(TRAILER_HOVER_DELAY_MS)

        val stream = trailerResolver.resolveTrailer(
            item = focusedTarget.item,
            knownItems = knownItems,
        )
        if (stream == null) {
            TrailerLog.d("no trailer or preview available for '${focusedTarget.item.name}' (${focusedTarget.item.id})")
            return@LaunchedEffect
        }

        controller.startStream(
            slotKey = focusedTarget.slotKey,
            stream = stream,
            item = focusedTarget.item,
            hostInCard = focusedTarget.hostInCard,
        )
    }

    return controller
}

/**
 * Hardware-accelerated TextureView surface sized cleanly behind the Hero scrim.
 * Fades smoothly from the backdrop image into live video on first decoded frame and never steals D-pad focus.
 */
@Composable
fun TrailerPreviewSurface(
    controller: TrailerPreviewController,
    slotKey: String,
    showBadge: Boolean = true,
    inCardHost: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // Exactly one TextureView per stream: either the expanded focused card or the Hero stage.
    val isAttached = controller.isPreparingOrPlayingFor(slotKey) && controller.activeHostInCard == inCardHost
    val isVisible = isAttached && controller.isPlayingFor(slotKey)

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

        DisposableEffect(controller, slotKey) {
            onDispose {
                textureViewRef.value?.let { tv ->
                    controller.detachTextureView(tv)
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
                    controller.attachTextureView(this)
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
            TrailerAudioStatusBadge(
                visible = isVisible,
                isMuted = controller.isMuted,
                isClipFallback = controller.activeStream?.isClipFallback == true,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 40.dp, bottom = 14.dp),
            )
        }
    }
}

@Composable
fun TrailerAudioStatusBadge(
    visible: Boolean,
    isMuted: Boolean,
    isClipFallback: Boolean,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(220)),
        exit = fadeOut(animationSpec = tween(160)),
        modifier = modifier,
    ) {
        val pillShape = RoundedCornerShape(999.dp)
        val kindLabel = if (isClipFallback) "PREVIEW" else "TRAILER"
        val hintLabel = if (isMuted) "$kindLabel  ·  Muted (Menu)" else "$kindLabel  ·  Sound On (Menu to mute)"
        Row(
            modifier = Modifier
                .clip(pillShape)
                .background(Color(0xC80A0A0A))
                .border(
                    width = 1.dp,
                    color = if (isMuted) TvColors.hairline else TvColors.accent.copy(alpha = 0.6f),
                    shape = pillShape,
                )
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = if (isMuted) {
                    Icons.AutoMirrored.Rounded.VolumeOff
                } else {
                    Icons.AutoMirrored.Rounded.VolumeUp
                },
                contentDescription = null,
                tint = if (isMuted) TvColors.textDim else TvColors.accent,
                modifier = Modifier.size(13.dp),
            )
            Text(
                text = hintLabel,
                color = TvColors.text,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.5.sp,
            )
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
