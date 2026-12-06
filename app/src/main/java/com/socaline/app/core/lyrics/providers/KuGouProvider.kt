package com.socaline.app.core.lyrics.providers

import android.util.Base64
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

class KuGouProvider(
    private val client: OkHttpClient,
    private val baseUrl: String = "https://lyrics.kugou.com"
) {
    suspend fun fetch(title: String, artist: String, durationSeconds: Long = 0): SyncedLyrics? =
        withContext(Dispatchers.IO) {
            val kw = URLEncoder.encode("$artist - $title".trim(' ', '-'), "UTF-8")
            val durMs = durationSeconds * 1000
            val searchUrl = "$baseUrl/search?ver=1&man=yes&client=pc&keyword=$kw&duration=$durMs&hash="
            val searchReq = Request.Builder().url(searchUrl).header("User-Agent", "Socaline/1.0").build()

            try {
                val (cid, accessKey) = client.newCall(searchReq).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                    val candidates = JSONObject(body).optJSONArray("candidates") ?: return@withContext null
                    if (candidates.length() == 0) return@withContext null
                    val best = (0 until candidates.length())
                        .mapNotNull { i -> candidates.optJSONObject(i) }
                        .filter { it.optString("id").isNotBlank() && it.optString("accesskey").isNotBlank() }
                        .maxByOrNull { item ->
                            LyricsMatchScorer.score(
                                title,
                                artist,
                                durMs,
                                item.optString("song"),
                                item.optString("singer"),
                                item.optLong("duration", 0L)
                            )
                        } ?: return@withContext null
                    Pair(best.optString("id"), best.optString("accesskey"))
                } ?: return@withContext null

                val encodedCid = URLEncoder.encode(cid, "UTF-8")
                val encodedAccessKey = URLEncoder.encode(accessKey, "UTF-8")
                val downUrl = "$baseUrl/download?ver=1&client=pc&id=$encodedCid&accesskey=$encodedAccessKey&fmt=lrc&charset=utf8"
                val downReq = Request.Builder().url(downUrl).header("User-Agent", "Socaline/1.0").build()

                client.newCall(downReq).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                    val b64 = JSONObject(body).optString("content")
                    if (b64.isNotEmpty()) {
                        val decodedBytes = try {
                            Base64.decode(b64, Base64.DEFAULT)
                        } catch (_: IllegalArgumentException) {
                            return@withContext null
                        }
                        val lrcText = String(decodedBytes, Charsets.UTF_8)
                        if (!NetworkBodyReader.withinTextCap(lrcText)) return@withContext null
                        val lines = LrcParser.parse(lrcText)
                        if (lines.isNotEmpty()) {
                            SyncedLyrics("KuGou", true, lines, lrcText)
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
