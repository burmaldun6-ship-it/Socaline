package com.socaline.app.core.lyrics.parsers

internal object GeniusHtmlParser {
    private val CONTAINER_OPEN = Regex(
        """<div\b[^>]*\bdata-lyrics-container\s*=\s*["']true["'][^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val EXCLUDED_OPEN = Regex(
        """<([a-z][a-z0-9]*)\b[^>]*\bdata-exclude-from-selection\s*=\s*["']true["'][^>]*>""",
        RegexOption.IGNORE_CASE
    )
    private val HTML_TAG = Regex("""<(/?)([a-z][a-z0-9]*)\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val VOID_TAGS = setOf(
        "area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr"
    )

    fun extractLyricsContainers(html: String): List<String> {
        val containers = mutableListOf<String>()
        var searchFrom = 0
        while (searchFrom < html.length) {
            val open = CONTAINER_OPEN.find(html, searchFrom) ?: break
            val contentStart = open.range.last + 1
            val close = findClosingTag(html, contentStart, "div")
            if (close == null) {
                searchFrom = contentStart
                continue
            }
            containers.add(removeExcludedContent(html.substring(contentStart, close.range.first)))
            searchFrom = close.range.last + 1
        }
        return containers
    }

    private fun removeExcludedContent(html: String): String {
        val result = StringBuilder()
        var cursor = 0
        while (cursor < html.length) {
            val open = EXCLUDED_OPEN.find(html, cursor) ?: break
            result.append(html, cursor, open.range.first)
            val tagName = open.groupValues[1].lowercase()
            val contentStart = open.range.last + 1
            // Genius marks its lyrics header and other UI with this attribute.
            // Skip the entire subtree before decoding HTML so it cannot join a lyric line.
            cursor = if (tagName in VOID_TAGS || open.value.endsWith("/>")) {
                contentStart
            } else {
                val close = findClosingTag(html, contentStart, tagName)
                close?.range?.last?.plus(1) ?: html.length
            }
        }
        result.append(html, cursor, html.length)
        return result.toString()
    }

    private fun findClosingTag(html: String, contentStart: Int, tagName: String): MatchResult? {
        var depth = 1
        for (tag in HTML_TAG.findAll(html, contentStart)) {
            if (!tag.groupValues[2].equals(tagName, ignoreCase = true)) continue
            if (tag.groupValues[1] == "/") {
                depth--
                if (depth == 0) return tag
            } else if (!tag.value.endsWith("/>")) {
                depth++
            }
        }
        return null
    }
}
