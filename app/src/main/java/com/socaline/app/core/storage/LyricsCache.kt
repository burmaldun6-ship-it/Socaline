package com.socaline.app.core.storage

import android.content.Context
import com.socaline.app.core.lyrics.models.LyricLine
import com.socaline.app.core.lyrics.models.SyncedLyrics
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LyricsCache(context: Context) {
    companion object {
        private const val SCHEMA_VERSION = 3
    }

    private val cacheDir = File(context.filesDir, "lyrics_cache").apply { mkdirs() }
    private val settings = SettingsRepository(context)

    fun get(trackId: Long): SyncedLyrics? {
        val file = cacheFile(trackId)
        if (!file.isFile) return null

        val retentionDays = settings.lyricsCacheRetentionDays
        if (retentionDays > 0) {
            val maxAgeMs = retentionDays.toLong() * 24 * 60 * 60 * 1000
            val age = System.currentTimeMillis() - file.lastModified()
            if (age > maxAgeMs) {
                file.delete()
                return null
            }
        }

        return try {
            val json = JSONObject(file.readText())
            if (json.optInt("schemaVersion", 1) != SCHEMA_VERSION) {
                file.delete()
                return null
            }
            val fetchedAtMs = json.optLong("fetchedAtMs", file.lastModified())
            if (retentionDays > 0 && System.currentTimeMillis() - fetchedAtMs > retentionDays.toLong() * 24 * 60 * 60 * 1000) {
                file.delete()
                return null
            }
            val provider = json.getString("provider")
            // Refetch entries from the removed provider through the remaining cascade.
            if (provider == "SimpMusic") {
                file.delete()
                return null
            }
            val isSynced = json.getBoolean("isSynced")
            val rawText = json.getString("rawText")
            val lines = mutableListOf<LyricLine>()
            val linesArray = json.optJSONArray("lines")
            if (linesArray != null) {
                for (i in 0 until linesArray.length()) {
                    val item = linesArray.optJSONObject(i) ?: continue
                    lines.add(LyricLine(item.optLong("timeMs", 0L), item.optString("text")))
                }
            }
            SyncedLyrics(provider, isSynced, lines, rawText, fetchedAtMs)
        } catch (_: Exception) {
            null
        }
    }

    @Synchronized
    fun put(trackId: Long, lyrics: SyncedLyrics) {
        var tempFile: File? = null
        try {
            tempFile = File.createTempFile("track_${trackId}_", ".tmp", cacheDir)
            val json = JSONObject()
            json.put("schemaVersion", SCHEMA_VERSION)
            json.put("provider", lyrics.provider)
            json.put("isSynced", lyrics.isSynced)
            json.put("rawText", lyrics.rawText)
            json.put("fetchedAtMs", lyrics.fetchedAtMs)

            val linesArray = JSONArray()
            for (line in lyrics.lines) {
                val item = JSONObject()
                item.put("timeMs", line.timeMs)
                item.put("text", line.text)
                linesArray.put(item)
            }
            json.put("lines", linesArray)

            tempFile.writeText(json.toString())
            if (!tempFile.renameTo(cacheFile(trackId))) {
                tempFile.delete()
            }
        } catch (_: Exception) {
            tempFile?.delete()
        }
    }

    private fun cacheFile(trackId: Long): File = File(cacheDir, "$trackId.json")
}
