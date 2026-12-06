package com.socaline.app.core.lyrics.providers

import kotlin.math.abs

/**
 * Единая оценка релевантности кандидатов для провайдеров текстов песен
 * по названию, исполнителю и длительности трека.
 */
internal object LyricsMatchScorer {
    private val NON_ALNUM = Regex("[^\\p{L}\\p{N}]+")

    fun normalize(value: String): String =
        value.lowercase().replace(NON_ALNUM, " ").trim()

    fun score(
        wantedTitle: String,
        wantedArtist: String,
        wantedDurationMs: Long,
        candidateTitle: String,
        candidateArtist: String,
        candidateDurationMs: Long
    ): Int {
        val wTitle = normalize(wantedTitle)
        val wArtist = normalize(wantedArtist)
        val cTitle = normalize(candidateTitle)
        val cArtist = normalize(candidateArtist)
        var total = 0

        if (wTitle.isNotEmpty() && cTitle.isNotEmpty()) {
            total += when {
                cTitle == wTitle -> 6
                cTitle.contains(wTitle) || wTitle.contains(cTitle) -> 3
                else -> 0
            }
        }
        if (wArtist.isNotEmpty() && cArtist.isNotEmpty()) {
            total += when {
                cArtist == wArtist -> 4
                cArtist.contains(wArtist) || wArtist.contains(cArtist) -> 2
                else -> 0
            }
        }
        if (wantedDurationMs > 0L && candidateDurationMs > 0L) {
            val delta = abs(wantedDurationMs - candidateDurationMs)
            total += when {
                delta <= 5_000L -> 4
                delta <= 15_000L -> 2
                else -> 0
            }
        }
        return total
    }
}
