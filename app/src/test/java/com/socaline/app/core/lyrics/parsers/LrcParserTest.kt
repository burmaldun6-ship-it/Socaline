package com.socaline.app.core.lyrics.parsers

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {
    @Test
    fun parsesStandardAndExtendedTimestamps() {
        val lines = LrcParser.parse(
            "[00:12.34]First <00:12.00>\n" +
                "[00:20.00][01:05.500]Second\n" +
                "[01:02:03.456]Hour line"
        )
        assertEquals(12_340L, lines[0].timeMs)
        assertEquals("First", lines[0].text)
        assertEquals(20_000L, lines[1].timeMs)
        assertEquals(65_500L, lines[2].timeMs)
        assertEquals("Second", lines[1].text)
        assertEquals(3_723_456L, lines[3].timeMs)
        assertEquals("Hour line", lines[3].text)
    }

    @Test
    fun parsesPlainTextWithoutTags() {
        val lines = LrcParser.parsePlain("[ar:Artist]\nHello\n[00:01.00]World\n")
        assertEquals(2, lines.size)
        assertEquals("Hello", lines[0].text)
        assertEquals(-1L, lines[0].timeMs)
        assertEquals("[00:01.00]World", lines[1].text)
        assertEquals(-1L, lines[1].timeMs)
    }
}
