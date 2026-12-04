package com.neekhar.jellyfinprojectortv.ui.player

import java.util.Locale

/**
 * Pure-Kotlin WebVTT timestamp shifter for client-side per-item Subtitle Offset.
 * Handles both `HH:MM:SS.mmm --> HH:MM:SS.mmm` and `MM:SS.mmm --> MM:SS.mmm` cue lines
 * while preserving cue positioning/alignment settings.
 */
object WebVttShifter {
    private val CUE_LINE_RE = Regex(
        """^(\s*)((?:\d{2,}:)?\d{2}:\d{2}\.\d{3})(\s*-->\s*)((?:\d{2,}:)?\d{2}:\d{2}\.\d{3})(.*)$""",
    )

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
        val dot = secPart.indexOf('.')
        if (dot <= 0 || dot == secPart.lastIndex) return null
        val s = secPart.substring(0, dot).toLongOrNull() ?: return null
        val msStr = secPart.substring(dot + 1).padEnd(3, '0').take(3)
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
