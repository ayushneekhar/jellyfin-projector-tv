package com.neekhar.jellyfinprojectortv.core.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.neekhar.jellyfinprojectortv.core.theme.TabularNumStyle
import com.neekhar.jellyfinprojectortv.core.theme.TvColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class IdleStage {
    ACTIVE,
    AMBIENT,
    AUTO_SLEEP,
}

/**
 * Tracks user input & active video playback across the app:
 * - After 5 minutes idle (browsing or paused), transitions to [IdleStage.AMBIENT].
 * - After 30 minutes idle (browsing or paused), transitions to [IdleStage.AUTO_SLEEP]
 *   so wake-locks are released and the projector can power down cleanly.
 */
class IdleTracker(
    private val monoClockMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val _lastActivityMonoMs = MutableStateFlow(monoClockMs())
    val lastActivityMonoMs: StateFlow<Long> = _lastActivityMonoMs.asStateFlow()

    private val _stage = MutableStateFlow(IdleStage.ACTIVE)
    val stage: StateFlow<IdleStage> = _stage.asStateFlow()

    @Volatile
    var isVideoActivelyPlaying: Boolean = false
        private set

    fun recordUserActivity() {
        _lastActivityMonoMs.value = monoClockMs()
        if (_stage.value != IdleStage.ACTIVE) {
            _stage.value = IdleStage.ACTIVE
        }
    }

    fun setVideoActivelyPlaying(playing: Boolean) {
        val prev = isVideoActivelyPlaying
        isVideoActivelyPlaying = playing
        if (playing) {
            _lastActivityMonoMs.value = monoClockMs()
            if (_stage.value != IdleStage.ACTIVE) {
                _stage.value = IdleStage.ACTIVE
            }
        } else if (prev) {
            // Just paused or stopped — start the idle countdown from right now
            _lastActivityMonoMs.value = monoClockMs()
        }
    }

    fun evaluateNow(nowMonoMs: Long = monoClockMs()): IdleStage {
        if (isVideoActivelyPlaying) {
            _lastActivityMonoMs.value = nowMonoMs
            _stage.value = IdleStage.ACTIVE
            return IdleStage.ACTIVE
        }
        val elapsed = (nowMonoMs - _lastActivityMonoMs.value).coerceAtLeast(0L)
        val next = when {
            elapsed >= AUTO_SLEEP_THRESHOLD_MS -> IdleStage.AUTO_SLEEP
            elapsed >= AMBIENT_THRESHOLD_MS -> IdleStage.AMBIENT
            else -> IdleStage.ACTIVE
        }
        if (_stage.value != next) {
            _stage.value = next
        }
        return next
    }

    companion object {
        const val AMBIENT_THRESHOLD_MS = 5L * 60_000L
        const val AUTO_SLEEP_THRESHOLD_MS = 30L * 60_000L
    }
}

/**
 * Minimal true-black ambient clock + dimmed poster screensaver for projector protection.
 * Gently shifts the clock position every minute to avoid static retention.
 */
@Composable
fun AmbientScreensaverOverlay(
    stage: IdleStage,
    backdropUrls: List<String>,
    pausedTitle: String?,
    modifier: Modifier = Modifier,
) {
    val visible = stage != IdleStage.ACTIVE
    var nowEpochMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var backdropIdx by remember { mutableIntStateOf(0) }
    var driftStep by remember { mutableIntStateOf(0) }

    LaunchedEffect(visible, backdropUrls.size) {
        if (!visible) return@LaunchedEffect
        var tick = 0
        while (true) {
            nowEpochMs = System.currentTimeMillis()
            if (tick > 0 && tick % 45 == 0 && backdropUrls.isNotEmpty()) {
                backdropIdx = (backdropIdx + 1) % backdropUrls.size
            }
            if (tick > 0 && tick % 60 == 0) {
                driftStep = (driftStep + 1) % 6
            }
            tick++
            delay(1_000L)
        }
    }

    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.US) }
    val dateFormat = remember { SimpleDateFormat("EEE, MMM d", Locale.ENGLISH) }
    val offsetXY = remember(driftStep) {
        when (driftStep) {
            0 -> IntOffset(0, 0)
            1 -> IntOffset(18, -10)
            2 -> IntOffset(-14, -14)
            3 -> IntOffset(-18, 12)
            4 -> IntOffset(14, 14)
            else -> IntOffset(6, -6)
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier.fillMaxSize(),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(TvColors.bg),
        ) {
            // Very dim poster backdrop in AMBIENT mode; pitch black in AUTO_SLEEP mode
            val bgUrl = if (stage == IdleStage.AMBIENT && backdropUrls.isNotEmpty()) {
                backdropUrls[backdropIdx % backdropUrls.size]
            } else {
                null
            }
            if (!bgUrl.isNullOrBlank()) {
                AsyncImage(
                    model = bgUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alpha = 0.14f,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(TvColors.bg.copy(alpha = 0.72f)),
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 56.dp, vertical = 48.dp)
                    .offset { offsetXY },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val now = Date(nowEpochMs)
                Text(
                    text = timeFormat.format(now),
                    color = if (stage == IdleStage.AUTO_SLEEP) TvColors.textDim else TvColors.text,
                    style = TabularNumStyle.copy(
                        fontSize = 64.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (-1.5).sp,
                    ),
                )
                Text(
                    text = dateFormat.format(now),
                    color = TvColors.textDim,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Normal,
                )

                Spacer(Modifier.height(6.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (stage == IdleStage.AUTO_SLEEP) TvColors.warn else TvColors.accent),
                    )
                    val statusLine = when {
                        stage == IdleStage.AUTO_SLEEP -> "Idle 30m · Display wake-lock released"
                        !pausedTitle.isNullOrBlank() -> "Paused · $pausedTitle · Press any key to resume"
                        else -> "Ambient · Press any key to wake"
                    }
                    Text(
                        text = statusLine,
                        color = TvColors.textFaint,
                        fontSize = 13.5.sp,
                    )
                }
            }
        }
    }
}
