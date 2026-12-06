package com.socaline.app.core.lyrics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import com.socaline.app.R
import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.lyrics.models.SyncedLyrics
import com.socaline.app.core.lyrics.providers.GeniusProvider
import com.socaline.app.core.lyrics.providers.KuGouProvider
import com.socaline.app.core.lyrics.providers.LrcRedProvider
import com.socaline.app.core.lyrics.providers.LrclibProvider
import com.socaline.app.core.lyrics.providers.MusixmatchProvider
import com.socaline.app.core.lyrics.providers.NetEaseProvider
import com.socaline.app.core.lyrics.providers.PetitLyricsProvider
import com.socaline.app.core.storage.LyricsCache
import com.socaline.app.core.storage.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

class LyricsEngine(
    context: Context,
    private val client: OkHttpClient,
    private val cache: LyricsCache = LyricsCache(context.applicationContext)
) {
    companion object {
        private const val NEGATIVE_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val NEGATIVE_CACHE_MAX = 100
    }

    private val appContext = context.applicationContext
    private val settings = SettingsRepository(appContext)

    private val negativeCache = object : LinkedHashMap<Long, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Long>): Boolean =
            size > NEGATIVE_CACHE_MAX
    }

    private val lrclib by lazy { LrclibProvider(client) }
    private val musixmatch by lazy { MusixmatchProvider(client, appContext) }
    private val lrcred by lazy { LrcRedProvider(client) }
    private val netease by lazy { NetEaseProvider(client) }
    private val kugou by lazy { KuGouProvider(client) }
    private val petitlyrics by lazy { PetitLyricsProvider(client) }
    private val genius by lazy { GeniusProvider(client) }

    private val providers: Map<String, suspend (String, String, Long) -> SyncedLyrics?> = mapOf(
        "lrclib" to { title, artist, durationMs -> lrclib.fetch(title, artist, durationMs) },
        "musixmatch" to { title, artist, durationMs -> musixmatch.fetch(title, artist, durationMs) },
        "lrcred" to { title, artist, durationMs -> lrcred.fetch(title, artist, durationMs) },
        "netease" to { title, artist, durationMs -> netease.fetch(title, artist, durationMs) },
        "kugou" to { title, artist, durationMs -> kugou.fetch(title, artist, durationMs / 1000) },
        "petitlyrics" to { title, artist, _ -> petitlyrics.fetch(title, artist) },
        "genius" to { title, artist, _ -> genius.fetch(title, artist) }
    )

    suspend fun getLyrics(
        trackId: Long,
        title: String,
        artist: String,
        durationMs: Long = 0,
        forceRefresh: Boolean = false
    ): SyncedLyrics? = withContext(Dispatchers.IO) {
        val cached = cache.get(trackId)
        if (!forceRefresh && cached != null) {
            AppLogger.d(
                "LyricsEngine",
                "Cache hit trackId=$trackId provider=\"${cached.provider}\" synced=${cached.isSynced} " +
                    "lines=${cached.lines.size}"
            )
            return@withContext cached
        }
        if (forceRefresh) {
            synchronized(negativeCache) { negativeCache.remove(trackId) }
        } else {
            val negAt = synchronized(negativeCache) { negativeCache[trackId] }
            if (negAt != null && System.currentTimeMillis() - negAt < NEGATIVE_CACHE_TTL_MS) {
                AppLogger.d("LyricsEngine", "Negative cache hit trackId=$trackId")
                return@withContext null
            }
        }

        val enabled = settings.lyricsProviderEnabled.split(",").toSet()
        val order = settings.lyricsProviderOrder.split(",")
        val active = order.filter { it in enabled }.mapNotNull { id ->
            providers[id]?.let { id to it }
        }
        AppLogger.i(
            "LyricsEngine",
            "getLyrics: trackId=$trackId ${AppLogger.media()} dur=$durationMs " +
                "forceRefresh=$forceRefresh parallel=${active.joinToString(",") { it.first }}"
        )
        if (active.isEmpty()) return@withContext null

        val result: SyncedLyrics? = coroutineScope {
            val channel = Channel<Pair<Int, SyncedLyrics?>>(active.size)
            val jobs = active.mapIndexed { index, (id, provider) ->
                launch {
                    val startedAt = System.currentTimeMillis()
                    val res = try {
                        provider(title, artist, durationMs)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        AppLogger.e("LyricsEngine", "Provider $id failed after ${System.currentTimeMillis() - startedAt} ms", e)
                        null
                    }
                    val elapsed = System.currentTimeMillis() - startedAt
                    if (res == null) {
                        AppLogger.d("LyricsEngine", "Provider $id returned no lyrics (${elapsed} ms)")
                    } else {
                        AppLogger.i(
                            "LyricsEngine",
                            "Provider $id returned provider=\"${res.provider}\" synced=${res.isSynced} " +
                                "lines=${res.lines.size} (${elapsed} ms)"
                        )
                    }
                    channel.send(index to res)
                }
            }

            var bestSynced: SyncedLyrics? = null
            var bestPlainIndex = Int.MAX_VALUE
            var bestPlain: SyncedLyrics? = null

            for (i in active.indices) {
                val (idx, res) = channel.receive()
                if (res != null) {
                    if (res.isSynced) {
                        bestSynced = res
                        jobs.forEach { it.cancel() }
                        break
                    } else if (idx < bestPlainIndex) {
                        bestPlainIndex = idx
                        bestPlain = res
                    }
                }
            }
            channel.close()
            bestSynced ?: bestPlain
        }

        if (result != null) {
            synchronized(negativeCache) { negativeCache.remove(trackId) }
            cache.put(trackId, result)
            AppLogger.i(
                "LyricsEngine",
                "Cached trackId=$trackId provider=\"${result.provider}\" lines=${result.lines.size}"
            )
            result
        } else {
            synchronized(negativeCache) { negativeCache[trackId] = System.currentTimeMillis() }
            AppLogger.w("LyricsEngine", "No lyrics found trackId=$trackId")
            if (forceRefresh) cached else null
        }
    }

    fun copyToClipboard(lyrics: SyncedLyrics): Boolean = try {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(appContext.getString(R.string.clipboard_label_lyrics), lyrics.getFullText())
        clipboard.setPrimaryClip(clip)
        true
    } catch (_: Exception) {
        false
    }
}
