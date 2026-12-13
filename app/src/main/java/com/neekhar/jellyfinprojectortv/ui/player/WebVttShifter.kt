package com.neekhar.jellyfinprojectortv.ui.player

import java.util.Locale
import kotlin.math.abs

data class WebVttCue(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

/**
 * Sorted list of [WebVttCue] entries augmented with parse-time prefix max-end metadata so
 * [WebVttShifter.activeCuesAt] can terminate backward scans exactly in O(log N + active) time
 * with no arbitrary duration cutoff (long signs, lyrics, and overlapping cues all work on rewind).
 */
internal class IndexedWebVttCues(
    private val cues: List<WebVttCue>,
    val prefixMaxEndMs: LongArray,
    val maxCueDurationMs: Long,
) : AbstractList<WebVttCue>(), RandomAccess {
    override val size: Int get() = cues.size
    override fun get(index: Int): WebVttCue = cues[index]
}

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
    private val BLOCK_SPLIT_RE = Regex("""\n[ \t]*\n+""")
    private val HEADER_BLOCK_RE = Regex("""^(?:WEBVTT|NOTE|STYLE|REGION)(?:\s|$)""")
    private val ASS_TAG_RE = Regex("""\{\\[^}]*\}""")
    private val BR_TAG_RE = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    private val KNOWN_SUBTITLE_TAG_RE = Regex(
        """</?(?:i|b|u|s|em|strong|strike|sub|sup|small|big|font|span|div|p|ruby|rt|c|v|lang)(?:(?:\.[^>\s]+)*(?:\s+[^>]*)?|\s*/?)>|<\d{1,3}:\d{2}(?::\d{2})?[.,]\d{1,3}>""",
        RegexOption.IGNORE_CASE,
    )
    private val NUMERIC_ENTITY_RE = Regex("""&#(?:x([0-9a-fA-F]{1,6})|([0-9]{1,7}));""")

    private fun normalizeNewlines(raw: String): String =
        raw.removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')

    private fun isHeaderOrCommentBlock(firstLine: String): Boolean =
        HEADER_BLOCK_RE.containsMatchIn(firstLine.trim().uppercase(Locale.US))

    fun shiftVtt(vttContent: String, offsetMs: Long): String {
        if (offsetMs == 0L || vttContent.isBlank()) return vttContent
        val normalized = normalizeNewlines(vttContent)
        val blocks = normalized.split(BLOCK_SPLIT_RE)
        val outBlocks = ArrayList<String>(blocks.size)

        for (block in blocks) {
            if (block.isBlank()) continue
            val lines = block.split('\n')
            if (lines.isEmpty()) continue
            if (isHeaderOrCommentBlock(lines[0])) {
                outBlocks.add(block)
                continue
            }

            var timingIdx = -1
            var match: MatchResult? = null
            val searchLimit = lines.size.coerceAtMost(3)
            for (i in 0 until searchLimit) {
                val m = CUE_LINE_RE.matchEntire(lines[i])
                if (m != null) {
                    timingIdx = i
                    match = m
                    break
                }
            }
            if (match == null || timingIdx < 0) {
                outBlocks.add(block)
                continue
            }

            val lead = match.groupValues[1]
            val startMs = parseTimestampMs(match.groupValues[2])
            val arrow = match.groupValues[3]
            val endMs = parseTimestampMs(match.groupValues[4])
            val tail = match.groupValues[5]
            if (startMs == null || endMs == null) {
                outBlocks.add(block)
                continue
            }

            val rawShiftedEnd = endMs + offsetMs
            if (rawShiftedEnd <= 0L) {
                // Drop cues that shift completely before 00:00:00.000
                continue
            }

            val shiftedStart = (startMs + offsetMs).coerceAtLeast(0L)
            val shiftedEnd = rawShiftedEnd.coerceAtLeast(shiftedStart + 1L)
            val shiftedTimingLine = buildString {
                append(lead)
                append(formatTimestampMs(shiftedStart))
                append(arrow)
                append(formatTimestampMs(shiftedEnd))
                append(tail)
            }
            val updatedLines = lines.toMutableList()
            updatedLines[timingIdx] = shiftedTimingLine
            outBlocks.add(updatedLines.joinToString("\n"))
        }

        return outBlocks.joinToString("\n\n")
    }

    /**
     * Parses WebVTT (or SRT) content into sorted [WebVttCue] entries for zero-reload in-memory
     * subtitle rendering with arbitrary millisecond offsets.
     */
    fun parseCues(vttContent: String): List<WebVttCue> {
        if (vttContent.isBlank()) return emptyList()
        val normalized = normalizeNewlines(vttContent)
        val blocks = normalized.trim().split(BLOCK_SPLIT_RE)
        val cues = ArrayList<WebVttCue>(blocks.size)

        for (block in blocks) {
            if (block.isBlank()) continue
            val lines = block.split('\n')
            if (lines.isEmpty()) continue
            if (isHeaderOrCommentBlock(lines[0])) {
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

        if (cues.isEmpty()) return emptyList()

        cues.sortWith(compareBy<WebVttCue>({ it.startMs }, { it.endMs }))
        val prefixMaxEnd = LongArray(cues.size)
        var runningMaxEnd = Long.MIN_VALUE
        var maxDuration = 0L
        for (i in cues.indices) {
            val c = cues[i]
            if (c.endMs > runningMaxEnd) runningMaxEnd = c.endMs
            prefixMaxEnd[i] = runningMaxEnd
            val dur = c.endMs - c.startMs
            if (dur > maxDuration) maxDuration = dur
        }
        return IndexedWebVttCues(
            cues = cues,
            prefixMaxEndMs = prefixMaxEnd,
            maxCueDurationMs = maxDuration,
        )
    }

    /**
     * Returns all cues active at [sourcePositionMs] using half-open `[startMs, endMs)` intervals
     * (where `sourcePositionMs = playbackMs - offsetMs`).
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

        val prefixMaxEnd = (cues as? IndexedWebVttCues)?.prefixMaxEndMs
        val active = ArrayList<WebVttCue>(2)
        // Walk backwards through preceding cues; stop immediately once no earlier cue can still be active
        var i = upperBound - 1
        while (i >= 0) {
            if (prefixMaxEnd != null && prefixMaxEnd[i] <= sourcePositionMs) {
                break
            }
            val c = cues[i]
            if (sourcePositionMs >= c.startMs && sourcePositionMs < c.endMs) {
                active.add(c)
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

    private fun decodeHtmlEntities(text: String): String {
        val withNumeric = NUMERIC_ENTITY_RE.replace(text) { m ->
            val hex = m.groupValues[1]
            val dec = m.groupValues[2]
            val cp = if (hex.isNotEmpty()) hex.toIntOrNull(16) else dec.toIntOrNull(10)
            if (cp != null && cp in 1..0x10FFFF && cp !in 0xD800..0xDFFF && Character.isValidCodePoint(cp)) {
                String(Character.toChars(cp))
            } else {
                m.value
            }
        }
        return withNumeric
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    private fun cleanCueLine(raw: String): String {
        val noAss = ASS_TAG_RE.replace(raw, "")
        val withBreaks = BR_TAG_RE.replace(noAss, "\n")
        val noTags = KNOWN_SUBTITLE_TAG_RE.replace(withBreaks, "")
        val decoded = decodeHtmlEntities(noTags)
        return if ('\n' in decoded) {
            decoded.split('\n')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        } else {
            decoded.trim()
        }
    }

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
