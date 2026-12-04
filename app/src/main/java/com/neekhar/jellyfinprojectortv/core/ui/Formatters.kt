package com.neekhar.jellyfinprojectortv.core.ui

import java.util.Locale

object Formatters {
    const val TICKS_PER_MS = 10_000L
    const val TICKS_PER_SECOND = 10_000_000L

    fun ticksToMs(ticks: Long?): Long {
        if (ticks == null || ticks <= 0L) return 0L
        return ticks / TICKS_PER_MS
    }

    fun msToTicks(ms: Long): Long = ms.coerceAtLeast(0L) * TICKS_PER_MS

    fun formatDurationMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1_000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatRuntimeShort(runtimeTicks: Long?): String {
        val totalMinutes = ticksToMs(runtimeTicks) / 60_000L
        if (totalMinutes <= 0L) return ""
        val hours = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return when {
            hours > 0L && mins > 0L -> "${hours}h ${mins}m"
            hours > 0L -> "${hours}h"
            else -> "${mins}m"
        }
    }

    fun formatEpisodeCode(season: Int?, episode: Int?): String {
        return when {
            season != null && episode != null -> "S${season} · E${episode}"
            episode != null -> "E${episode}"
            else -> ""
        }
    }

    fun formatResolution(width: Int?, height: Int?): String {
        val w = width ?: 0
        val h = height ?: 0
        return when {
            w >= 3800 || h >= 2100 -> "4K"
            w >= 1900 || h >= 1000 -> "1080p"
            w >= 1200 || h >= 700 -> "720p"
            h > 0 -> "${h}p"
            else -> ""
        }
    }

    fun displayLanguageName(code: String?): String {
        val clean = code?.trim()?.lowercase(Locale.US).orEmpty()
        if (clean.isEmpty() || clean == "und") return ""
        val map = mapOf(
            "eng" to "English",
            "en" to "English",
            "hin" to "Hindi",
            "hi" to "Hindi",
            "jpn" to "Japanese",
            "ja" to "Japanese",
            "kor" to "Korean",
            "ko" to "Korean",
            "spa" to "Spanish",
            "es" to "Spanish",
            "fre" to "French",
            "fra" to "French",
            "fr" to "French",
            "ger" to "German",
            "deu" to "German",
            "de" to "German",
            "tam" to "Tamil",
            "tel" to "Telugu",
            "mar" to "Marathi",
            "ben" to "Bengali",
        )
        return map[clean] ?: runCatching {
            Locale.forLanguageTag(clean).getDisplayLanguage(Locale.ENGLISH)
                .takeIf { it.isNotBlank() && !it.equals(clean, ignoreCase = true) }
        }.getOrNull() ?: clean.uppercase(Locale.US)
    }

    fun playedFraction(positionTicks: Long, runtimeTicks: Long?): Float {
        if (positionTicks <= 0L || runtimeTicks == null || runtimeTicks <= 0L) return 0f
        return (positionTicks.toFloat() / runtimeTicks.toFloat()).coerceIn(0f, 1f)
    }

    fun formatFileSize(bytes: Long?): String {
        val b = bytes ?: return ""
        if (b <= 0L) return ""
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            b >= gb -> String.format(Locale.US, "%.1f GB", b / gb)
            b >= mb -> String.format(Locale.US, "%.1f MB", b / mb)
            else -> String.format(Locale.US, "%.0f KB", b / kb)
        }
    }
}
