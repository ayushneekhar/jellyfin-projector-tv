package com.neekhar.jellyfinprojectortv.ui.player

import java.util.Locale
import kotlin.math.abs

data class WebVttCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Pure-Kotlin WebVTT parser and timestamp shifter for client-side per-item Subtitle Sync.
 * Handles both `HH:MM:SS.mmm --> HH:MM:SS.mmm` and `MM:SS.mmm --> MM:SS.mmm` cue lines
 * (dot or comma millis) while preserving cue positioning/alignment settings.
 */
object WebVttShifter {
    const val SUBTITLE_OFFSET_MIN_MS: Long = -300_000L
    const val SUBTITLE_OFFSET_MAX_MS: Long = 300_000L

    private val CUE_LINE_RE = Regex(
        """^(\s*)((?:\d{1,3}:)?\d{2}:\d{2}[.,]\d{1,3})(\s*-->\s*)((?:\d{1,3}:)?\d{2}:\d{2}[.,]\d{1,3})(.*)$""",
    )
    private val TAG_STRIP_RE = Regex("""<[^>]+>|\{\\[^}]*\}""")

    fun shiftVtt(vttContent: String, offsetMs: Long): String {
        if (offsetMs == 0L || vttContent.isBlank()) return vttContent
        val normalized = vttContent.replace("\r\n", "\n")
        val out = StringBuilder(normalized.length + 64)
        normalized.lineSequence().forEachIndexed { idx, line ->
            if (idx > 0) out.append('\n')
            val m = CUE_LINE_RE.matchEntire(line)
            if (m == null) {
                out.append(line)
            } else {
                val lead = m.groupValues[1]
                val startMs = parseTimestampMs(m.groupValues[2])
                val arrow = m.groupValues[3]
                val endMs = parseTimestampMs(m.groupValues[4])
                val tail = m.groupValues[5]
                if (startMs == null || endMs == null) {
                    out.append(line)
                } else {
                    val shiftedStart = (startMs + offsetMs).coerceAtLeast(0L)
                    val shiftedEnd = (endMs + offsetMs).coerceAtLeast(shiftedStart + 1L)
                    out.append(lead)
                        .append(formatTimestampMs(shiftedStart))
                        .append(arrow)
                        .append(formatTimestampMs(shiftedEnd))
                        .append(tail)
                }
            }
        }
        return out.toString()
    }

    /**
     * Parses WebVTT (or SRT) content into sorted [WebVttCue] entries for zero-reload in-memory
     * subtitle rendering with arbitrary millisecond offsets.
     */
    fun parseCues(vttContent: String): List<WebVttCue> {
        if (vttContent.isBlank()) return emptyList()
        val normalized = vttContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
        val blocks = normalized.trim().split(Regex("""\n{2,}"""))
        val cues = ArrayList<WebVttCue>(blocks.size)

        for (block in blocks) {
            val lines = block.split('\n')
            if (lines.isEmpty()) continue
            val firstUpper = lines[0].trim().uppercase(Locale.US)
            if (firstUpper.startsWith("WEBVTT") ||
                firstUpper.startsWith("NOTE") ||
                firstUpper.startsWith("STYLE") ||
                firstUpper.startsWith("REGION")
            ) {
                continue
            }

            var timingIdx = -1
            var match: MatchResult? = null
            val searchLimit = lines.size.coerceAtMost(3)
            for (i in 0 until searchLimit) {
                val m = CUE_LINE_RE.matchEntire(lines[i].trim())
                if (m != null) {
                    timingIdx = i
                    match = m
                    break
                }
            }
            if (match == null || timingIdx < 0) continue

            val startMs = parseTimestampMs(match.groupValues[2]) ?: continue
            val endMs = parseTimestampMs(match.groupValues[4]) ?: continue
            if (endMs <= startMs) continue

            val payload = lines
                .drop(timingIdx + 1)
                .map { cleanCueLine(it) }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            if (payload.isEmpty()) continue

            cues.add(WebVttCue(startMs = startMs, endMs = endMs, text = payload))
        }

        cues.sortWith(compareBy<WebVttCue>({ it.startMs }, { it.endMs }))
        return cues
    }

    /**
     * Returns all cues active at [sourcePositionMs] (where `sourcePositionMs = playbackMs - offsetMs`).
     * Positive `offsetMs` delays subtitles; negative `offsetMs` advances subtitles.
     */
    fun activeCuesAt(cues: List<WebVttCue>, sourcePositionMs: Long): List<WebVttCue> {
        if (cues.isEmpty() || sourcePositionMs < 0L) return emptyList()
        // Binary search for the first cue with startMs > sourcePositionMs
        var lo = 0
        var hi = cues.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (cues[mid].startMs <= sourcePositionMs) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        val upperBound = lo
        if (upperBound == 0) return emptyList()

        val active = ArrayList<WebVttCue>(2)
        // Walk backwards through nearby preceding cues (handles overlapping dialogue lines cleanly)
        var i = upperBound - 1
        while (i >= 0) {
            val c = cues[i]
            if (sourcePositionMs >= c.startMs && sourcePositionMs < c.endMs) {
                active.add(c)
            } else if (sourcePositionMs - c.startMs > 60_000L) {
                break
            }
            i--
        }
        if (active.size > 1) {
            active.reverse()
        }
        return active
    }

    fun formatOffsetLabel(offsetMs: Long): String {
        if (offsetMs == 0L) return "0.0s"
        val sign = if (offsetMs > 0L) "+" else "-"
        val absMs = abs(offsetMs)
        return if (absMs % 100L == 0L) {
            String.format(Locale.US, "%s%.1fs", sign, absMs / 1000.0)
        } else {
            String.format(Locale.US, "%s%.2fs", sign, absMs / 1000.0)
        }
    }

    fun formatOffsetDetailed(offsetMs: Long): String {
        if (offsetMs == 0L) return "0.0s (0 ms)"
        val sign = if (offsetMs > 0L) "+" else "-"
        val absMs = abs(offsetMs)
        return String.format(Locale.US, "%s%.2fs (%s%d ms)", sign, absMs / 1000.0, sign, absMs)
    }

    fun withCacheBustQueryParam(url: String, cacheBust: Long): String {
        if (url.isBlank() || cacheBust <= 0L || url.startsWith("file://", ignoreCase = true)) {
            return url
        }
        val qIdx = url.indexOf('?')
        val base = if (qIdx >= 0) url.substring(0, qIdx) else url
        val existingParams = if (qIdx >= 0) {
            url.substring(qIdx + 1)
                .split('&')
                .filter { it.isNotBlank() && !it.startsWith("_cb=", ignoreCase = true) }
        } else {
            emptyList()
        }
        val allParams = existingParams + "_cb=$cacheBust"
        return "$base?${allParams.joinToString("&")}"
    }

    private fun cleanCueLine(raw: String): String =
        TAG_STRIP_RE.replace(raw, "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .trim()

    fun parseTimestampMs(ts: String): Long? {
        val parts = ts.trim().split(':')
        val h: Long
        val m: Long
        val secPart: String
        when (parts.size) {
            3 -> {
                h = parts[0].toLongOrNull() ?: return null
                m = parts[1].toLongOrNull() ?: return null
                secPart = parts[2]
            }
            2 -> {
                h = 0L
                m = parts[0].toLongOrNull() ?: return null
                secPart = parts[1]
            }
            else -> return null
        }
        val sep = secPart.indexOf('.').let { if (it >= 0) it else secPart.indexOf(',') }
        if (sep <= 0 || sep == secPart.lastIndex) return null
        val s = secPart.substring(0, sep).toLongOrNull() ?: return null
        val msStr = secPart.substring(sep + 1).padEnd(3, '0').take(3)
        val ms = msStr.toLongOrNull() ?: return null
        return ((h * 3600L) + (m * 60L) + s) * 1000L + ms
    }

    fun formatTimestampMs(totalMs: Long): String {
        val safe = totalMs.coerceAtLeast(0L)
        val hours = safe / 3_600_000L
        val minutes = (safe % 3_600_000L) / 60_000L
        val seconds = (safe % 60_000L) / 1_000L
        val millis = safe % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d.%03d", hours, minutes, seconds, millis)
    }
}
