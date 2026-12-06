package com.socaline.app.core.lyrics.providers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Тесты LyricsMatchScorer против актуального API score()/normalize(). */
class LyricsMatchScorerTest {

    @Test
    fun exactMatchScoresHighest() {
        val score = LyricsMatchScorer.score(
            wantedTitle = "Bohemian Rhapsody",
            wantedArtist = "Queen",
            wantedDurationMs = 354_000,
            candidateTitle = "Bohemian Rhapsody",
            candidateArtist = "Queen",
            candidateDurationMs = 354_000
        )
        assertEquals(14, score)
    }

    @Test
    fun penalizedOnArtistAndDurationMismatch() {
        val exactScore = LyricsMatchScorer.score(
            wantedTitle = "Bohemian Rhapsody",
            wantedArtist = "Queen",
            wantedDurationMs = 354_000,
            candidateTitle = "Bohemian Rhapsody",
            candidateArtist = "Queen",
            candidateDurationMs = 354_000
        )
        val mismatchScore = LyricsMatchScorer.score(
            wantedTitle = "Bohemian Rhapsody",
            wantedArtist = "Queen",
            wantedDurationMs = 354_000,
            candidateTitle = "Bohemian Rhapsody (Cover)",
            candidateArtist = "Unknown Artist",
            candidateDurationMs = 180_000
        )
        assertEquals(3, mismatchScore)
        assertTrue("Exact score ($exactScore) must be much higher than mismatch score ($mismatchScore)", exactScore > mismatchScore)
    }

    @Test
    fun titleFuzzyNormalizingHandlesFeaturesAndParentheses() {
        val s1 = LyricsMatchScorer.score(
            wantedTitle = "Starboy",
            wantedArtist = "The Weeknd",
            wantedDurationMs = 230_000,
            candidateTitle = "Starboy (feat. Daft Punk)",
            candidateArtist = "The Weeknd",
            candidateDurationMs = 230_000
        )
        assertEquals(11, s1)
    }

    @Test
    fun normalizeStripsCaseAndPunctuation() {
        assertEquals("starboy feat daft punk", LyricsMatchScorer.normalize("Starboy (feat. Daft Punk)!"))
        assertEquals("", LyricsMatchScorer.normalize("  !!!  "))
    }

    @Test
    fun durationScoringBoundaries() {
        fun durationScore(deltaMs: Long): Int = LyricsMatchScorer.score(
            wantedTitle = "",
            wantedArtist = "",
            wantedDurationMs = 300_000,
            candidateTitle = "",
            candidateArtist = "",
            candidateDurationMs = 300_000 + deltaMs
        )
        assertEquals(4, durationScore(5_000))
        assertEquals(2, durationScore(5_001))
        assertEquals(2, durationScore(15_000))
        assertEquals(0, durationScore(15_001))
    }

    @Test
    fun zeroDurationsSkipScoring() {
        val score = LyricsMatchScorer.score(
            wantedTitle = "X",
            wantedArtist = "",
            wantedDurationMs = 0,
            candidateTitle = "X",
            candidateArtist = "",
            candidateDurationMs = 0
        )
        assertEquals(6, score)
    }
}
