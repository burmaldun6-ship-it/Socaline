package com.socaline.app.core.lyrics.providers

import com.socaline.app.core.lyrics.models.SyncedLyrics
import com.socaline.app.core.lyrics.parsers.LrcParser
import com.socaline.app.core.soundcloud.NetworkBodyReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder

class LrclibProvider(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://lrclib.net"
) {
    suspend fun fetch(title: String, artist: String, durationMs: Long = 0): SyncedLyrics? = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("$title $artist".trim(), "UTF-8")
        val url = "$baseUrl/api/search?q=$q"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Socaline/1.0 (Android)")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                val array = JSONArray(body)
                if (array.length() == 0) return@withContext null

                val best = (0 until array.length())
                    .mapNotNull { i -> array.optJSONObject(i) }
                    .maxByOrNull { item ->
                        val hitTitle = item.optString("trackName")
                        val hitArtist = item.optString("artistName")
                        val hitDurMs = (item.optDouble("duration", 0.0) * 1000).toLong()
                        val baseScore = LyricsMatchScorer.score(title, artist, durationMs, hitTitle, hitArtist, hitDurMs)
                        val syncedBonus = if (item.optString("syncedLyrics").isNotEmpty()) 1 else 0
                        baseScore * 2 + syncedBonus
                    } ?: return@withContext null

                val synced = best.optString("syncedLyrics")
                    .takeIf { it.isNotEmpty() && !best.isNull("syncedLyrics") && NetworkBodyReader.withinTextCap(it) }
                val plain = best.optString("plainLyrics")
                    .takeIf { it.isNotEmpty() && !best.isNull("plainLyrics") && NetworkBodyReader.withinTextCap(it) }

                if (synced != null) {
                    val lines = LrcParser.parse(synced)
                    if (lines.isNotEmpty()) {
                        return@withContext SyncedLyrics("LRCLIB", true, lines, synced)
                    }
                }

                if (plain != null) {
                    val lines = LrcParser.parsePlain(plain)
                    if (lines.isNotEmpty()) {
                        return@withContext SyncedLyrics("LRCLIB", false, lines, plain)
                    }
                }
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
