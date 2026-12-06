package com.socaline.app.core.lyrics.providers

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

class NetEaseProvider(private val client: OkHttpClient) {
    suspend fun fetch(title: String, artist: String, durationMs: Long = 0): SyncedLyrics? = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode("$title $artist".trim(), "UTF-8")
        val searchReq = Request.Builder()
            .url("https://music.163.com/api/search/get?s=$q&type=1&offset=0&limit=5")
            .header("Referer", "https://music.163.com")
            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
            .build()

        try {
            val songId = client.newCall(searchReq).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return@withContext null
                if (songs.length() == 0) return@withContext null
                val best = (0 until songs.length())
                    .mapNotNull { i -> songs.optJSONObject(i) }
                    .filter { it.optLong("id", 0) > 0 }
                    .maxByOrNull { item ->
                        val hitTitle = item.optString("name")
                        val hitArtist = item.optJSONArray("artists")?.optJSONObject(0)?.optString("name").orEmpty()
                        val hitDurMs = item.optLong("duration", 0L)
                        LyricsMatchScorer.score(title, artist, durationMs, hitTitle, hitArtist, hitDurMs)
                    } ?: return@withContext null
                best.optLong("id").takeIf { it > 0 }
            } ?: return@withContext null

            val lyricReq = Request.Builder()
                .url("https://music.163.com/api/song/lyric?os=pc&id=$songId&lv=-1&kv=-1&tv=-1")
                .header("Referer", "https://music.163.com")
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
                .build()

            client.newCall(lyricReq).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                val lrcText = JSONObject(body).optJSONObject("lrc")?.optString("lyric")
                if (!lrcText.isNullOrEmpty() && NetworkBodyReader.withinTextCap(lrcText)) {
                    if (lrcText.contains("纯音乐")) return@withContext null
                    val lines = LrcParser.parse(lrcText)
                    if (lines.isNotEmpty()) {
                        SyncedLyrics("NetEase", true, lines, lrcText)
                    } else null
                } else null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}
