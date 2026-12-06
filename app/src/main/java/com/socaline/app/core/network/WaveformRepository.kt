package com.socaline.app.core.network

import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.soundcloud.NetworkBodyReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Единая точка загрузки waveform SoundCloud (JSON с целыми сэмплами, 0 = тишина,
 * нормализация по максимуму). Обслуживает окна инструментальной тишины в караоке;
 * загружается один раз в общий LRU-кэш.
 */
object WaveformRepository {
    private const val MAX_ENTRIES = 32

    private val cache = object : LinkedHashMap<String, List<Float>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Float>>): Boolean =
            size > MAX_ENTRIES
    }

    private fun get(url: String): List<Float>? {
        val hit = synchronized(cache) { cache[url] }
        if (hit != null) AppLogger.d("Waveform", "cache hit: ${hit.size} samples")
        return hit
    }

    private fun put(url: String, samples: List<Float>) = synchronized(cache) { cache[url] = samples }

    /** Скачивает и нормализует сэмплы волны (0..1). null — нет данных. */
    suspend fun fetch(client: OkHttpClient, url: String?): List<Float>? = withContext(Dispatchers.IO) {
        val safeUrl = UrlValidator.parseHttpsUrl(url) ?: return@withContext null
        val key = safeUrl.toString()
        get(key)?.let { return@withContext it }
        try {
            val request = Request.Builder().url(safeUrl).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext null
                val body = NetworkBodyReader.readJson(response) ?: return@withContext null
                val samples = JSONObject(body).optJSONArray("samples") ?: return@withContext null
                val count = samples.length()
                if (count == 0) return@withContext null

                var maxVal = 1
                for (i in 0 until count) {
                    val v = samples.optInt(i, 0)
                    if (v > maxVal) maxVal = v
                }
                val normalized = List(count) { i ->
                    (samples.optInt(i, 0).toFloat() / maxVal).coerceIn(0f, 1f)
                }
                AppLogger.d("Waveform", "downloaded: ${normalized.size} samples (max=$maxVal)")
                put(key, normalized)
                normalized
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /** Окна инструментальных пауз (>= 3с) по огибающей волны для обратного отсчёта караоке. */
    suspend fun detectSilenceWindows(
        client: OkHttpClient,
        waveformUrl: String?,
        durationMs: Long
    ): List<Pair<Long, Long>> = withContext(Dispatchers.IO) {
        if (waveformUrl.isNullOrEmpty() || durationMs <= 0) return@withContext emptyList()
        try {
            val samples = fetch(client, waveformUrl) ?: return@withContext emptyList()
            if (samples.isEmpty()) return@withContext emptyList()

            val cutoff = 0.15
            val stepMs = durationMs.toDouble() / samples.size
            val gaps = mutableListOf<Pair<Long, Long>>()
            var gapStart: Long? = null

            for (i in samples.indices) {
                val amp = samples[i]
                if (amp <= cutoff) {
                    if (gapStart == null) gapStart = (i * stepMs).toLong()
                } else {
                    if (gapStart != null) {
                        val gapEnd = (i * stepMs).toLong()
                        if ((gapEnd - gapStart) >= 3000) gaps.add(gapStart to gapEnd)
                        gapStart = null
                    }
                }
            }
            if (gapStart != null && durationMs - gapStart >= 3000) {
                gaps.add(gapStart to durationMs)
            }
            AppLogger.d("Waveform", "silence windows: ${gaps.size} (cutoff 0.15, ≥3с)")
            gaps
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
}
