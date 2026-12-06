package com.socaline.app.core.lyrics.providers

import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.lyrics.models.SyncedLyrics
import com.socaline.app.core.lyrics.parsers.LrcParser
import com.socaline.app.core.soundcloud.NetworkBodyReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder

class LrcRedProvider(private val client: OkHttpClient) {
    private data class Hit(
        val isrc: String,
        val durationMs: Long,
        val score: Int
    )

    suspend fun fetch(title: String, artist: String, durationMs: Long = 0): SyncedLyrics? =
        withContext(Dispatchers.IO) {
            val q = URLEncoder.encode("$title $artist".trim(), "UTF-8")
            val searchUrl = "https://lrc.red/search.json?q=$q"
            val request = Request.Builder()
                .url(searchUrl)
                .header("User-Agent", "Socaline/1.0 (Android)")
                .build()

            try {
                AppLogger.d("LrcRed", "Search ${AppLogger.media()} durationMs=$durationMs")
                val isrc = client.newCall(request).execute().use { response ->
                    AppLogger.d("LrcRed", "Search response http=${response.code}")
                    if (!response.isSuccessful) {
                        AppLogger.w("LrcRed", "Search failed http=${response.code}")
                        return@withContext null
                    }
                    val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                    val hits = JSONObject(body).optJSONArray("hits") ?: return@withContext null
                    if (hits.length() == 0) {
                        AppLogger.i("LrcRed", "No hits for ${AppLogger.media()}")
                        return@withContext null
                    }
                    val best = (0 until hits.length())
                        .mapNotNull { index ->
                            val item = hits.optJSONObject(index) ?: return@mapNotNull null
                            val hitIsrc = item.optString("isrc")
                            if (!NetworkBodyReader.isSafeSegment(hitIsrc)) return@mapNotNull null
                            val hitTitle = item.optString("title")
                            val hitArtist = item.optString("artist")
                            val hitDuration = (item.optDouble("duration", 0.0) * 1000).toLong()
                            Hit(
                                hitIsrc,
                                hitDuration,
                                LyricsMatchScorer.score(title, artist, durationMs, hitTitle, hitArtist, hitDuration)
                            )
                        }
                        .maxByOrNull { it.score }
                    if (best == null || best.score < 4) {
                        AppLogger.i("LrcRed", "No relevant hit (best=${best?.score ?: -1})")
                        return@withContext null
                    }
                    AppLogger.i("LrcRed", "Selected hit isrc=[REDACTED] durationMs=${best.durationMs} score=${best.score}")
                    best.isrc
                } ?: return@withContext null

                val lrcUrl = "https://lrc.red/s/$isrc.lrc"
                val lrcReq = Request.Builder()
                    .url(lrcUrl)
                    .header("User-Agent", "Socaline/1.0 (Android)")
                    .build()

                client.newCall(lrcReq).execute().use { response ->
                    AppLogger.d("LrcRed", "Lyrics response http=${response.code}")
                    if (!response.isSuccessful) {
                        AppLogger.w("LrcRed", "Lyrics fetch failed http=${response.code}")
                        return@withContext null
                    }
                    val lrcText = NetworkBodyReader.readText(response) ?: return@withContext null
                    val lines = LrcParser.parse(lrcText)
                    if (lines.isNotEmpty()) {
                        AppLogger.i("LrcRed", "Synced lyrics lines=${lines.size}")
                        SyncedLyrics("BetterLyrics (lrc.red)", true, lines, lrcText)
                    } else {
                        val plainLines = LrcParser.parsePlain(lrcText)
                        if (plainLines.isNotEmpty()) {
                            AppLogger.i("LrcRed", "Plain lyrics lines=${plainLines.size} (unsynced)")
                            SyncedLyrics("BetterLyrics (lrc.red)", false, plainLines, lrcText)
                        } else {
                            AppLogger.w("LrcRed", "Empty lyrics payload")
                            null
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e("LrcRed", "Fetch failed", e)
                null
            }
        }
}
