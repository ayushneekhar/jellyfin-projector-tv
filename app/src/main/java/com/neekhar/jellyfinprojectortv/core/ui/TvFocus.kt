package com.neekhar.jellyfinprojectortv.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.delay

/**
 * Reliably requests Compose focus across frame boundaries.
 *
 * In Jetpack Compose for TV, calling `focusRequester.requestFocus()` once in `LaunchedEffect(Unit)`
 * frequently fails when the target lives inside a `LazyColumn`, `LazyRow`, `LazyVerticalGrid`,
 * `AnimatedVisibility`, or newly mounted overlay because its `FocusTargetNode` has not yet been
 * laid out and attached on frame 0.
 *
 * This helper yields via [withFrameNanos] and retries across frames until the target attaches and
 * accepts focus (or [maxAttempts] is reached).
 */
suspend fun FocusRequester.requestFocusWithRetry(
    maxAttempts: Int = 12,
    isTargetFocused: (() -> Boolean)? = null,
): Boolean {
    repeat(maxAttempts) { attempt ->
        withFrameNanos { }
        val requested = runCatching {
            requestFocus()
            true
        }.getOrDefault(false)
        if (requested) {
            if (isTargetFocused == null) {
                return true
            }
            withFrameNanos { }
            if (isTargetFocused()) {
                return true
            }
        }
        if (attempt >= 3) {
            delay(32L)
        }
    }
    return false
}

/**
 * Declarative initial-focus / focus-restoration effect for TV screens, popups, modals, and drawers.
 *
 * Re-runs whenever [enabled] becomes true or any of [key1]/[key2]/[key3] changes.
 */
@Composable
fun RequestInitialFocus(
    focusRequester: FocusRequester,
    enabled: Boolean = true,
    key1: Any? = Unit,
    key2: Any? = Unit,
    key3: Any? = Unit,
    isTargetFocused: (() -> Boolean)? = null,
) {
    LaunchedEffect(focusRequester, enabled, key1, key2, key3) {
        if (enabled) {
            focusRequester.requestFocusWithRetry(isTargetFocused = isTargetFocused)
        }
    }
}
