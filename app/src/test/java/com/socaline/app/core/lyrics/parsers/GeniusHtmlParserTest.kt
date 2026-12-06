package com.socaline.app.core.lyrics.parsers

import org.junit.Assert.assertEquals
import org.junit.Test

class GeniusHtmlParserTest {
    @Test
    fun removesContributorsAndTitleBeforeLyricsWithoutLosingFirstLine() {
        val html = """
            <div data-lyrics-container="true" class="Lyrics__Container-sc-example">
                <div data-exclude-from-selection="true" class="LyricsHeader__Container-sc-example">
                    <button><span><span>15 Contributors</span></span></button>
                    <div><div><h2>Prettiest Dolphin Lyrics</h2></div></div>
                </div>First line<br/>Second <i>line</i>
            </div>
        """.trimIndent()

        assertEquals(
            listOf("First line<br/>Second <i>line</i>"),
            GeniusHtmlParser.extractLyricsContainers(html).map { it.trim() }
        )
    }

    @Test
    fun keepsAllLyricsContainersAndNestedAnnotations() {
        val html = """
            <div data-lyrics-container="true">First <a href="/annotation"><span>line</span></a><div>Nested lyric</div><br/>Last line</div>
            <aside>You might also like</aside>
            <div data-lyrics-container="true"></div>
            <div data-lyrics-container="true">Next verse<br/>Final line</div>
        """.trimIndent()

        assertEquals(
            listOf(
                "First <a href=\"/annotation\"><span>line</span></a><div>Nested lyric</div><br/>Last line",
                "",
                "Next verse<br/>Final line"
            ),
            GeniusHtmlParser.extractLyricsContainers(html)
        )
    }

    @Test
    fun removesNestedExcludedElementsAndKeepsFollowingLyrics() {
        val html = """
            <div data-lyrics-container="true">First<br/><span data-exclude-from-selection="true"><span>Embed</span>123</span>Second<br/><div data-exclude-from-selection="true"><div>More UI</div></div>Third</div>
        """.trimIndent()

        assertEquals(listOf("First<br/>Second<br/>Third"), GeniusHtmlParser.extractLyricsContainers(html))
    }

    @Test
    fun preservesLyricWordsThatResembleMetadataAndEncodedText() {
        val html = """
            <div data-lyrics-container="true">15 Contributors<br/>Prettiest Dolphin Lyrics<br/>Rock &amp; roll<br/><span data-exclude-from-selection="false">Keep me</span></div>
        """.trimIndent()

        assertEquals(
            listOf("15 Contributors<br/>Prettiest Dolphin Lyrics<br/>Rock &amp; roll<br/><span data-exclude-from-selection=\"false\">Keep me</span>"),
            GeniusHtmlParser.extractLyricsContainers(html)
        )
    }

    @Test
    fun handlesSingleQuotedAttributesAndExcludedVoidElements() {
        val html = """
            <div data-lyrics-container = 'true'><div data-exclude-from-selection = 'true'><div>Header</div></div>First<img data-exclude-from-selection='true' alt='UI'> line<br/>Second</div>
        """.trimIndent()

        assertEquals(listOf("First line<br/>Second"), GeniusHtmlParser.extractLyricsContainers(html))
    }

    @Test
    fun ignoresPageWithoutLyricsContainers() {
        assertEquals(emptyList<String>(), GeniusHtmlParser.extractLyricsContainers("<div>Page header</div>"))
    }
}
