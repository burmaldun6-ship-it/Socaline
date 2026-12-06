package com.socaline.app.core.lyrics.providers

import android.content.Context
import com.socaline.app.core.lyrics.models.LyricLine
import com.socaline.app.core.lyrics.models.SyncedLyrics
import com.socaline.app.core.lyrics.parsers.LrcParser
import com.socaline.app.core.soundcloud.NetworkBodyReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import kotlin.math.abs

class MusixmatchProvider(
    private val client: OkHttpClient,
    context: Context,
    private val apiBase: String = API_BASE
) {
    private val prefs = context.applicationContext.getSharedPreferences("mxm", Context.MODE_PRIVATE)

    companion object {
        private const val API_BASE = "https://apic.musixmatch.com/ws/1.1"
        private const val APP_ID = "android-player-v1.0"
        private const val USER_AGENT = "Dalvik/2.1.0 (Linux; U; Android 17)"
        private const val SOURCE = "Musixmatch"

        private val tokenMutex = Mutex()

        @Volatile
        private var cachedToken: String? = null
    }

    private fun requestId(): String = UUID.randomUUID().toString().replace("-", "")

    private suspend fun fetchJson(url: String): JSONObject? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Cookie", "AWSELB=0; AWSELBCORS=0")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val text = NetworkBodyReader.readJson(response) ?: return@withContext null
            try { JSONObject(text) } catch (_: Exception) { null }
        }
    }

    private fun usableToken(value: String?): String? = value?.takeIf {
        it.isNotBlank() && it != "null" && it.any { char -> char != '0' }
    }

    private fun invalidateToken() {
        cachedToken = null
        prefs.edit().remove("token").apply()
    }

    private suspend fun ensureToken(forceRefresh: Boolean = false): String? {
        if (!forceRefresh) {
            cachedToken?.let { return it }
        }
        return tokenMutex.withLock {
            if (!forceRefresh) {
                cachedToken?.let { return@withLock it }
                usableToken(prefs.getString("token", null))?.let {
                    cachedToken = it
                    return@withLock it
                }
            }
            for (backoff in listOf(0L, 500L, 1000L, 2000L, 3000L)) {
                if (backoff > 0) delay(backoff)
                val root = fetchJson("$apiBase/token.get?user_language=en&app_id=$APP_ID&t=${requestId()}")
                    ?: continue
                val message = root.optJSONObject("message") ?: continue
                if (message.optJSONObject("header")?.optInt("status_code", 0) != 200) continue
                usableToken(message.optJSONObject("body")?.optString("user_token"))?.let { token ->
                    cachedToken = token
                    prefs.edit().putString("token", token).apply()
                    return@withLock token
                }
            }
            null
        }
    }

    private suspend fun callWithToken(buildUrl: (String) -> String): JSONObject? {
        repeat(2) { attempt ->
            val token = ensureToken(forceRefresh = attempt > 0) ?: return null
            val root = fetchJson(buildUrl(token)) ?: return null
            val message = root.optJSONObject("message") ?: return null
            val status = message.optJSONObject("header")?.optInt("status_code", 0) ?: 0
            if (status == 401) {
                invalidateToken()
                return@repeat
            }
            return if (status == 200) message.optJSONObject("body") else null
        }
        return null
    }

    private suspend fun findTrack(title: String, artist: String, durationMs: Long): Long? {
        val qTrack = URLEncoder.encode(title, "UTF-8")
        val qArtist = URLEncoder.encode(artist, "UTF-8")
        val duration = if (durationMs > 0) "&q_duration=${durationMs / 1000}" else ""
        val body = callWithToken { token ->
            "$apiBase/track.search?page_size=10&page=1&s_track_rating=desc" +
                "&q_track=$qTrack&q_artist=$qArtist&usertoken=$token&format=json" +
                "&app_id=$APP_ID&t=${requestId()}$duration"
        } ?: return null
        val list = body.optJSONArray("track_list") ?: return null

        val wantedTitle = LyricsMatchScorer.normalize(title)
        val wantedArtist = LyricsMatchScorer.normalize(artist)
        var bestId: Long? = null
        var bestScore = 0
        for (i in 0 until list.length()) {
            val track = list.optJSONObject(i)?.optJSONObject("track") ?: continue
            val id = track.optLong("track_id", -1)
            if (id <= 0) continue
            val name = LyricsMatchScorer.normalize(track.optString("track_name"))
            val artistName = LyricsMatchScorer.normalize(track.optString("artist_name"))
            var score = 0
            if (name == wantedTitle) score += 5
            else if (name.isNotEmpty() && wantedTitle.isNotEmpty() &&
                (name.contains(wantedTitle) || wantedTitle.contains(name))
            ) score += 3
            if (artistName == wantedArtist) score += 5
            else if (artistName.isNotEmpty() && wantedArtist.isNotEmpty() &&
                (artistName.contains(wantedArtist) || wantedArtist.contains(artistName))
            ) score += 3
            val lengthMs = track.optLong("track_length", 0) * 1000
            if (durationMs > 0 && lengthMs > 0) {
                val diff = abs(lengthMs - durationMs)
                score += when {
                    diff <= 3000 -> 6
                    diff <= 10000 -> 4
                    diff <= 30000 -> 2
                    else -> 0
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        return if (bestScore >= 3) bestId else null
    }

    private fun parseRichsync(body: String): List<LyricLine> {
        val lines = try { JSONArray(body) } catch (_: Exception) { return emptyList() }
        val result = mutableListOf<LyricLine>()
        for (i in 0 until lines.length()) {
            val line = lines.optJSONObject(i) ?: continue
            val text = line.optString("x").trim()
            if (text.isEmpty()) continue
            result.add(LyricLine((line.optDouble("ts", 0.0) * 1000).toLong(), text))
        }
        return result
    }

    private fun parseSubtitleJson(body: String): List<LyricLine> {
        val lines = try { JSONArray(body) } catch (_: Exception) { return emptyList() }
        val result = mutableListOf<LyricLine>()
        for (i in 0 until lines.length()) {
            val line = lines.optJSONObject(i) ?: continue
            val total = line.optJSONObject("time")?.optDouble("total", 0.0) ?: 0.0
            val text = line.optString("text").ifEmpty { "♪" }
            result.add(LyricLine((total * 1000).toLong(), text))
        }
        return result
    }

    private suspend fun fetchLyrics(trackId: Long): SyncedLyrics? {
        val body = callWithToken { token ->
            "$apiBase/macro.subtitles.get?namespace=lyrics_richsynched" +
                "&optional_calls=track.richsync&subtitle_format=lrc&track_id=$trackId" +
                "&f_subtitle_length_max_deviation=40&usertoken=$token&format=json" +
                "&app_id=$APP_ID&t=${requestId()}"
        } ?: return null
        val calls = body.optJSONObject("macro_calls") ?: return null

        val richMessage = calls.optJSONObject("track.richsync.get")?.optJSONObject("message")
        if (richMessage?.optJSONObject("header")?.optInt("status_code", 0) == 200) {
            val richBody = richMessage.optJSONObject("body")
                ?.optJSONObject("richsync")?.optString("richsync_body")
            if (!richBody.isNullOrEmpty() && NetworkBodyReader.withinTextCap(richBody)) {
                val lines = parseRichsync(richBody)
                if (lines.isNotEmpty()) return SyncedLyrics(SOURCE, true, lines, richBody)
            }
        }

        val subtitleMessage = calls.optJSONObject("track.subtitles.get")?.optJSONObject("message")
        if (subtitleMessage?.optJSONObject("header")?.optInt("status_code", 0) == 200) {
            val subBody = subtitleMessage.optJSONObject("body")
                ?.optJSONArray("subtitle_list")?.optJSONObject(0)
                ?.optJSONObject("subtitle")?.optString("subtitle_body")
            if (!subBody.isNullOrEmpty() && NetworkBodyReader.withinTextCap(subBody)) {
                val lines = parseSubtitleJson(subBody).ifEmpty { LrcParser.parse(subBody) }
                if (lines.isNotEmpty()) return SyncedLyrics(SOURCE, true, lines, subBody)
            }
        }

        val lyricsMessage = calls.optJSONObject("track.lyrics.get")?.optJSONObject("message")
        if (lyricsMessage?.optJSONObject("header")?.optInt("status_code", 0) == 200) {
            val plainBody = lyricsMessage.optJSONObject("body")
                ?.optJSONObject("lyrics")?.optString("lyrics_body")
            if (!plainBody.isNullOrEmpty() && NetworkBodyReader.withinTextCap(plainBody)) {
                val lines = LrcParser.parsePlain(plainBody)
                if (lines.isNotEmpty()) return SyncedLyrics(SOURCE, false, lines, plainBody)
            }
        }
        return null
    }

    suspend fun fetch(title: String, artist: String, durationMs: Long = 0): SyncedLyrics? =
        withContext(Dispatchers.IO) {
            try {
                val trackId = findTrack(title, artist, durationMs) ?: return@withContext null
                fetchLyrics(trackId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
}
