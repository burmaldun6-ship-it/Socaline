package com.socaline.app.core.lyrics.providers

import android.util.Base64
import android.util.Xml
import com.socaline.app.core.lyrics.models.SyncedLyrics
import com.socaline.app.core.lyrics.parsers.LrcParser
import com.socaline.app.core.soundcloud.NetworkBodyReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.StringReader

class PetitLyricsProvider(private val client: OkHttpClient) {
    suspend fun fetch(title: String, artist: String): SyncedLyrics? = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
            .add("key_title", title)
            .add("key_artist", artist)
            .add("terminalType", "10")
            .add("clientAppId", "socaline_app")
            .build()

        val request = Request.Builder()
            .url("https://api.petitlyrics.com/api/getLyrics")
            .post(form)
            .header("User-Agent", "Socaline/1.0")
            .build()

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = NetworkBodyReader.readText(response) ?: return@withContext null
                val b64 = extractLyricsDataXml(body) ?: return@withContext null
                val decodedBytes = try {
                    Base64.decode(b64, Base64.DEFAULT)
                } catch (_: IllegalArgumentException) {
                    return@withContext null
                }
                val decoded = String(decodedBytes, Charsets.UTF_8)
                if (!NetworkBodyReader.withinTextCap(decoded)) return@withContext null
                val lines = LrcParser.parse(decoded)
                if (lines.isNotEmpty()) {
                    SyncedLyrics("PetitLyrics", true, lines, decoded)
                } else {
                    val plainLines = LrcParser.parsePlain(decoded)
                    if (plainLines.isNotEmpty()) {
                        SyncedLyrics("PetitLyrics", false, plainLines, decoded)
                    } else null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun extractLyricsDataXml(xmlText: String): String? {
        return try {
            val parser = Xml.newPullParser().apply {
                setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
                setInput(StringReader(xmlText))
            }
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG && parser.name == "lyricsData") {
                    val text = parser.nextText().trim()
                    if (text.isNotEmpty()) return text
                }
                event = parser.next()
            }
            null
        } catch (_: Exception) {
            null
        }
    }
}
