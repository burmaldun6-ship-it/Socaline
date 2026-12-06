package com.socaline.app.core.lyrics.providers

import androidx.core.text.HtmlCompat
import com.socaline.app.core.lyrics.models.LyricLine
import com.socaline.app.core.lyrics.models.SyncedLyrics
import com.socaline.app.core.lyrics.parsers.GeniusHtmlParser
import com.socaline.app.core.lyrics.parsers.LrcParser
import com.socaline.app.core.network.UrlValidator
import com.socaline.app.core.soundcloud.NetworkBodyReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

class GeniusProvider(
    private val client: OkHttpClient
) {
    companion object {
        private val BR_TAG = Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE)
    }

    suspend fun fetch(title: String, artist: String): SyncedLyrics? = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("$title $artist".trim(), "UTF-8")
        val searchReq = Request.Builder()
            .url("https://genius.com/api/search/multi?q=$q")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()

        try {
            val songUrl = client.newCall(searchReq).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                val root = JSONObject(body)
                val sections = root.optJSONObject("response")?.optJSONArray("sections") ?: return@withContext null

                var candidateUrl: String? = null
                for (i in 0 until sections.length()) {
                    val sec = sections.optJSONObject(i) ?: continue
                    if (sec.optString("type") == "song") {
                        val hits = sec.optJSONArray("hits")
                        if (hits != null && hits.length() > 0) {
                            candidateUrl = hits.optJSONObject(0)?.optJSONObject("result")?.optString("url")
                            break
                        }
                    }
                }
                UrlValidator.parseHttpsUrl(candidateUrl, *UrlValidator.GENIUS_DOMAINS)
            } ?: return@withContext null

            val pageReq = Request.Builder()
                .url(songUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()

            val plainText = client.newCall(pageReq).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val html = NetworkBodyReader.readJson(response) ?: return@withContext null
                extractLyricsContainers(html)
            }

            if (plainText.isNotEmpty()) {
                val plainLines = plainText.lines()
                    .map { it.trim() }
                    .filter { it.isNotEmpty() && !LrcParser.isMetadataLine(it) }
                if (plainLines.isNotEmpty()) {
                    SyncedLyrics(
                        provider = "Genius",
                        isSynced = false,
                        lines = plainLines.map { LyricLine(-1L, it) },
                        rawText = plainText
                    )
                } else null
            } else null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    internal fun extractLyricsContainers(html: String): String {
        val sb = StringBuilder()
        for (rawChunk in GeniusHtmlParser.extractLyricsContainers(html)) {
            val withNewlines = BR_TAG.replace(rawChunk, "\n")
            val decoded = HtmlCompat.fromHtml(
                withNewlines.replace("\n", "<br/>"),
                HtmlCompat.FROM_HTML_MODE_LEGACY
            ).toString()
            sb.append(decoded).append("\n")
        }
        return sb.toString().trim()
    }
}
