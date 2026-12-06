package com.socaline.app.core.lyrics.models

data class LyricLine(
    val timeMs: Long,
    val text: String
)

data class SyncedLyrics(
    val provider: String,
    val isSynced: Boolean,
    val lines: List<LyricLine>,
    val rawText: String,
    val fetchedAtMs: Long = System.currentTimeMillis()
) {
    fun getFullText(): String = lines.joinToString("\n") { it.text }

    fun findActiveIndex(currentPositionMs: Long): Int {
        if (lines.isEmpty() || currentPositionMs < lines[0].timeMs) return -1
        var low = 0
        var high = lines.lastIndex
        var result = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].timeMs <= currentPositionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }
}
