package com.socaline.app.core.lyrics.parsers

import com.socaline.app.core.lyrics.models.LyricLine
import java.util.regex.Pattern

object LrcParser {
    private val TIMESTAMP = Pattern.compile("(?:(\\d{1,2}):)?(\\d{1,2}):(\\d{2})(?:[.,](\\d{1,3}))?")
    private val TAG_CLEANER = Pattern.compile("<[^>]+>")

    fun isMetadataLine(line: String): Boolean =
        line.startsWith("[") && line.endsWith("]")

    fun parse(lrcContent: String): List<LyricLine> {
        val lines = mutableListOf<LyricLine>()
        var offsetMs = 0L
        for (raw in lrcContent.lines()) {
            val trimmed = raw.trim()
            if (trimmed.startsWith("[offset:", ignoreCase = true) && trimmed.endsWith("]")) {
                offsetMs = (trimmed.substring(8, trimmed.length - 1).trim().toLongOrNull() ?: 0L) * 10L
                continue
            }
            val stamps = mutableListOf<Long>()
            var end = 0
            while (end < trimmed.length && trimmed[end] == '[') {
                val close = trimmed.indexOf(']', end + 1)
                if (close == -1) break
                val time = parseTimestamp(trimmed.substring(end + 1, close)) ?: break
                stamps.add(time)
                end = close + 1
            }
            if (stamps.isEmpty()) continue
            val cleanText = TAG_CLEANER.matcher(trimmed.substring(end)).replaceAll("").trim()
            if (cleanText.isEmpty()) continue
            stamps.forEach { lines.add(LyricLine((it - offsetMs).coerceAtLeast(0L), cleanText)) }
        }
        return lines.sortedBy { it.timeMs }
    }

    private fun parseTimestamp(value: String): Long? {
        val matcher = TIMESTAMP.matcher(value)
        if (!matcher.matches()) return null
        val hours = matcher.group(1)?.toLongOrNull() ?: 0L
        val minutes = matcher.group(2)?.toLongOrNull() ?: return null
        val seconds = matcher.group(3)?.toLongOrNull() ?: return null
        val fraction = matcher.group(4) ?: "0"
        val millis = when (fraction.length) {
            1 -> fraction.toLong() * 100
            2 -> fraction.toLong() * 10
            else -> fraction.take(3).toLong()
        }
        return ((hours * 60 + minutes) * 60 + seconds) * 1000 + millis
    }

    fun parsePlain(plainText: String): List<LyricLine> {
        return plainText.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !isMetadataLine(it) }
            .map { LyricLine(-1L, it) }
    }
}
