package com.socaline.app.core.soundcloud

import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.network.UrlValidator
import com.socaline.app.core.soundcloud.models.Artist
import com.socaline.app.core.soundcloud.models.AudioQuality
import com.socaline.app.core.soundcloud.models.DiscoveryItem
import com.socaline.app.core.soundcloud.models.DiscoverySection
import com.socaline.app.core.soundcloud.models.Playlist
import com.socaline.app.core.soundcloud.models.SearchTab
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.core.soundcloud.models.Transcoding
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder

class SoundCloudClient(
    val parser: SoundCloudParser,
    private val client: OkHttpClient,
    private val apiBase: String = API_BASE,
    private val cacheDir: File? = null
) {
    companion object {
        private const val API_BASE = "https://api-v2.soundcloud.com"
        private const val TAG = "SoundCloudClient"
        private const val SEARCH_CACHE_TTL_MS = 5 * 60 * 1000L
        private const val SEARCH_CACHE_MAX = 60
        private const val PLAYLIST_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val PLAYLIST_CACHE_MAX = 40
        private const val ARTIST_CACHE_TTL_MS = 10 * 60 * 1000L
        private const val ARTIST_CACHE_MAX = 30
        private const val STREAM_CACHE_TTL_MS = 4 * 60 * 1000L
        private const val STREAM_CACHE_MAX = 40
        private const val TRACK_CACHE_TTL_MS = 15 * 60 * 1000L
        private const val TRACK_CACHE_MAX = 500
        private const val DISCOVERY_CACHE_FILE = "discovery_cache.json"
    }

    private data class SearchCacheEntry(val results: List<Any>, val atMs: Long)
    private data class PlaylistCacheEntry(val tracks: List<Track>, val atMs: Long)
    private data class ArtistCacheEntry(val artist: Artist, val atMs: Long)
    private data class StreamCacheEntry(val url: String, val atMs: Long)
    private data class TrackCacheEntry(val track: Track, val atMs: Long)

    private val streamUrlCache = object : LinkedHashMap<String, StreamCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StreamCacheEntry>): Boolean =
            size > STREAM_CACHE_MAX
    }

    private val trackCache = object : LinkedHashMap<Long, TrackCacheEntry>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, TrackCacheEntry>): Boolean =
            size > TRACK_CACHE_MAX
    }

    private val searchCache = object : LinkedHashMap<String, SearchCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SearchCacheEntry>): Boolean =
            size > SEARCH_CACHE_MAX
    }

    private val playlistCache = object : LinkedHashMap<String, PlaylistCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PlaylistCacheEntry>): Boolean =
            size > PLAYLIST_CACHE_MAX
    }

    private val artistCache = object : LinkedHashMap<Long, ArtistCacheEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, ArtistCacheEntry>): Boolean =
            size > ARTIST_CACHE_MAX
    }

    @Synchronized
    private fun getCachedSearch(key: String): List<Any>? {
        val entry = searchCache[key] ?: return null
        if (System.currentTimeMillis() - entry.atMs > SEARCH_CACHE_TTL_MS) {
            searchCache.remove(key)
            return null
        }
        return entry.results.toList()
    }

    @Synchronized
    private fun putCachedSearch(key: String, results: List<Any>) {
        searchCache[key] = SearchCacheEntry(results.toList(), System.currentTimeMillis())
    }

    private fun playlistCacheKey(playlistId: Long?, urn: String?): String? = when {
        urn != null -> "urn:$urn"
        playlistId != null -> "id:$playlistId"
        else -> null
    }

    @Synchronized
    fun getCachedPlaylistTracks(playlistId: Long?, urn: String?): List<Track>? {
        val key = playlistCacheKey(playlistId, urn) ?: return null
        val entry = playlistCache[key] ?: return null
        if (System.currentTimeMillis() - entry.atMs > PLAYLIST_CACHE_TTL_MS) {
            playlistCache.remove(key)
            return null
        }
        return entry.tracks.toList()
    }

    @Synchronized
    private fun putCachedPlaylistTracks(playlistId: Long?, urn: String?, tracks: List<Track>) {
        if (tracks.isEmpty()) return
        val key = playlistCacheKey(playlistId, urn) ?: return
        playlistCache[key] = PlaylistCacheEntry(tracks.toList(), System.currentTimeMillis())
    }

    @Synchronized
    fun getCachedArtistDetails(userId: Long): Artist? {
        val entry = artistCache[userId] ?: return null
        if (System.currentTimeMillis() - entry.atMs > ARTIST_CACHE_TTL_MS) {
            artistCache.remove(userId)
            return null
        }
        return entry.artist
    }

    @Synchronized
    private fun putCachedArtistDetails(userId: Long, artist: Artist) {
        artistCache[userId] = ArtistCacheEntry(artist, System.currentTimeMillis())
    }

    private val _deepScanRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val deepScanRequests: SharedFlow<Unit> = _deepScanRequests

    /** Кэш discovery на жизнь процесса: при перезапуске приложения обновляется. */
    @Volatile
    private var discoveryCache: List<DiscoverySection>? = null

    /** Прогрев client_id на старте приложения: к первому поиску ключ уже готов. */
    suspend fun prewarmClientId() {
        try {
            parser.getClientId()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Недоступность сети на старте не должна мешать UI.
        }
    }

    suspend fun runDeepScan(): Boolean = parser.runDeepScan()

    private suspend fun callApi(build: (String) -> Request): Response? = withContext(Dispatchers.IO) {
        var clientId = try {
            parser.getClientId()
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            _deepScanRequests.tryEmit(Unit)
            throw e
        }
        var request = build(clientId)
        var response = client.newCall(request).execute()
        if (response.code == 401) {
            val rejectedCode = response.code
            val endpoint = request.url.encodedPath
            response.close()
            AppLogger.w(TAG, AppLogger.redact("Client key rejected (http=$rejectedCode, endpoint=$endpoint, attempt=1)"))
            parser.invalidateClientId()
            clientId = try {
                parser.getClientId(forceRefresh = true, allowDeepScan = false)
            } catch (e: SoundCloudParser.DeepScanRequiredException) {
                _deepScanRequests.tryEmit(Unit)
                throw e
            }
            request = build(clientId)
            response = client.newCall(request).execute()
            if (response.code == 401) {
                AppLogger.w(TAG, AppLogger.redact("Client key rejected (http=${response.code}, endpoint=$endpoint, attempt=2)"))
            }
        }
        response
    }

    suspend fun search(
        query: String,
        tab: SearchTab = SearchTab.ALL,
        limit: Int = 20,
        offset: Int = 0
    ): List<Any> = withContext(Dispatchers.IO) {
        if (UrlValidator.isSoundCloudWebUrl(query)) {
            val resolved = resolveUrl(query)
            return@withContext if (resolved != null) listOf(resolved) else emptyList()
        }

        val cacheKey = "${tab.name}|$limit|$offset|${query.trim().lowercase()}"
        getCachedSearch(cacheKey)?.let { return@withContext it }

        AppLogger.i(TAG, "search: q=${AppLogger.short(query)} tab=$tab limit=$limit offset=$offset")
        val encoded = URLEncoder.encode(query, "UTF-8")
        val endpoint = when (tab) {
            SearchTab.ALL -> "/search?q=$encoded&limit=$limit&offset=$offset&client_id=%CID%"
            SearchTab.TRACKS -> "/search/tracks?q=$encoded&limit=$limit&offset=$offset&client_id=%CID%"
            SearchTab.PEOPLE -> "/search/users?q=$encoded&limit=$limit&offset=$offset&client_id=%CID%"
            SearchTab.PLAYLISTS -> "/search/playlists_without_albums?q=$encoded&limit=$limit&offset=$offset&client_id=%CID%"
            SearchTab.ALBUMS -> "/search/albums?q=$encoded&limit=$limit&offset=$offset&client_id=%CID%"
        }

        val results = mutableListOf<Any>()
        try {
            callApi { cid -> request("$apiBase${endpoint.replace("%CID%", cid)}") }?.use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val body = NetworkBodyReader.readJson(response) ?: return@withContext emptyList()
                val collection = JSONObject(body).optJSONArray("collection") ?: return@withContext emptyList()
                for (i in 0 until collection.length()) {
                    val item = collection.optJSONObject(i) ?: continue
                    when (item.optNonNullString("kind")) {
                        "track" -> results.add(parseTrack(item))
                        "user" -> results.add(parseArtist(item))
                        "playlist" -> results.add(parsePlaylist(item))
                        else -> when {
                            item.has("media") -> results.add(parseTrack(item))
                            item.has("followers_count") -> results.add(parseArtist(item))
                            item.has("track_count") -> results.add(parsePlaylist(item))
                        }
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, AppLogger.redact("Search failed"), e)
            throw e
        }
        AppLogger.i(TAG, "search: ${results.size} results (tab=$tab offset=$offset)")
        if (results.isNotEmpty()) putCachedSearch(cacheKey, results)
        results
    }

    suspend fun resolveUrl(url: String): Any? = withContext(Dispatchers.IO) {
        if (!UrlValidator.isSoundCloudWebUrl(url)) return@withContext null
        val encoded = URLEncoder.encode(url.trim(), "UTF-8")
        try {
            callApi { cid -> request("$apiBase/resolve?url=$encoded&client_id=$cid") }?.use { response ->
                if (!response.isSuccessful) return@withContext null
                val item = JSONObject(NetworkBodyReader.readJson(response) ?: "{}")
                when (item.optNonNullString("kind")) {
                    "track" -> parseTrack(item)
                    "user" -> parseArtist(item)
                    "playlist" -> parsePlaylist(item)
                    else -> null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, AppLogger.redact("Resolve failed"), e)
            null
        }
    }

    @Synchronized
    private fun getCachedStreamUrl(key: String): String? {
        val entry = streamUrlCache[key] ?: return null
        if (System.currentTimeMillis() - entry.atMs > STREAM_CACHE_TTL_MS) {
            streamUrlCache.remove(key)
            return null
        }
        return entry.url
    }

    @Synchronized
    private fun putCachedStreamUrl(key: String, url: String) {
        streamUrlCache[key] = StreamCacheEntry(url, System.currentTimeMillis())
    }

    suspend fun prefetchStreamUrl(
        track: Track,
        qualityPreference: AudioQuality = AudioQuality.AUTO
    ) {
        try {
            resolveStreamUrl(track, qualityPreference)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Фоновый префетч не должен прерывать воспроизведение.
        }
    }

    class DrmProtectedTrackException : Exception("Track only provides DRM-encrypted streams")

    suspend fun resolveStreamUrl(
        track: Track,
        qualityPreference: AudioQuality = AudioQuality.AUTO
    ): String? = withContext(Dispatchers.IO) {
        if (track.transcodings.isEmpty()) {
            AppLogger.w(TAG, "stream: no transcodings for trackId=${track.id}")
            return@withContext null
        }
        val playable = track.transcodings.filterNot { t ->
            val p = t.formatProtocol.lowercase()
            val m = t.mimeType.lowercase()
            p.contains("encrypted") || m.contains("encrypted")
        }
        if (playable.isEmpty()) {
            AppLogger.w(TAG, "stream: all transcodings are DRM-encrypted for trackId=${track.id}")
            throw DrmProtectedTrackException()
        }
        val candidates = rankTranscodings(playable, qualityPreference)
        AppLogger.d(TAG, "stream: trackId=${track.id} quality=$qualityPreference candidates=${candidates.size}")

        val isTestApiBase = apiBase.toHttpUrlOrNull()?.let { !it.isHttps } == true

        for (chosen in candidates) {
            getCachedStreamUrl(chosen.url)?.let {
                AppLogger.d(TAG, "stream: cache hit trackId=${track.id}")
                return@withContext it
            }
            AppLogger.d(TAG, "stream: try ${chosen.formatProtocol}/${chosen.mimeType}")
            val streamUrl = if (isTestApiBase) {
                chosen.url.toHttpUrlOrNull()
            } else {
                UrlValidator.parseHttpsUrl(chosen.url, "soundcloud.com")
            }
            if (streamUrl == null) {
                AppLogger.w(TAG, AppLogger.redact("Rejected untrusted transcoding url"))
                continue
            }

            try {
                val resolved = callApi { cid ->
                    request(streamUrl.newBuilder().setQueryParameter("client_id", cid).build().toString())
                }?.use { response ->
                    if (!response.isSuccessful) {
                        AppLogger.w(TAG, "stream: resolve http=${response.code} protocol=${chosen.formatProtocol}")
                        null
                    } else {
                        JSONObject(NetworkBodyReader.readJson(response) ?: "{}").optNonNullString("url")
                    }
                }
                if (!resolved.isNullOrEmpty()) {
                    val safeResolved = if (isTestApiBase) {
                        resolved.toHttpUrlOrNull()?.toString()
                    } else {
                        UrlValidator.parseHttpsUrl(resolved, *UrlValidator.SOUNDCLOUD_STREAM_DOMAINS)?.toString()
                    }
                    if (safeResolved != null) {
                        AppLogger.d(TAG, "stream: chosen ${chosen.formatProtocol}/${chosen.mimeType}")
                        putCachedStreamUrl(chosen.url, safeResolved)
                        return@withContext safeResolved
                    } else {
                        AppLogger.w(TAG, "stream: rejected untrusted resolved stream host")
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SoundCloudParser.DeepScanRequiredException) {
                throw e
            } catch (e: Exception) {
                AppLogger.e(TAG, AppLogger.redact("Stream resolve failed"), e)
            }
        }
        AppLogger.w(TAG, "stream: no playable transcoding for trackId=${track.id}")
        null
    }

    private fun rankTranscodings(
        transcodings: List<Transcoding>,
        quality: AudioQuality
    ): List<Transcoding> {
        fun score(t: Transcoding): Int {
            val protocol = t.formatProtocol.lowercase()
            val mime = t.mimeType.lowercase()
            if (protocol.contains("encrypted") || mime.contains("encrypted")) return 100
            val progressive = protocol == "progressive"
            val mpeg = mime.contains("mpeg")
            val compact = mime.contains("opus") || mime.contains("ogg")
            return when (quality) {
                AudioQuality.HIGH_MP3 -> when {
                    progressive && mpeg -> 0
                    mpeg -> 1
                    progressive -> 2
                    else -> 3
                }
                AudioQuality.DATA_SAVER -> when {
                    compact -> 0
                    progressive && mpeg -> 1
                    progressive -> 2
                    else -> 3
                }
                AudioQuality.AUTO -> when {
                    progressive && mpeg -> 0
                    progressive -> 1
                    mpeg -> 2
                    else -> 3
                }
            }
        }
        return transcodings.withIndex()
            .sortedWith(compareBy<IndexedValue<Transcoding>>({ score(it.value) }, { it.index }))
            .map { it.value }
    }

    suspend fun getRelatedTracks(trackId: Long, limit: Int = 15): List<Track> = withContext(Dispatchers.IO) {
        val tracks = mutableListOf<Track>()
        try {
            callApi { cid -> request("$apiBase/tracks/$trackId/related?limit=$limit&client_id=$cid") }?.use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val collection = JSONObject(NetworkBodyReader.readJson(response) ?: "{}").optJSONArray("collection") ?: JSONArray()
                for (i in 0 until collection.length()) {
                    val item = collection.optJSONObject(i) ?: continue
                    tracks.add(parseTrack(item))
                }
                AppLogger.d(TAG, "related $trackId: ${tracks.size} tracks")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, AppLogger.redact("Related tracks failed"), e)
        }
        tracks
    }

    suspend fun getArtistDetails(userId: Long): Artist? = withContext(Dispatchers.IO) {
        getCachedArtistDetails(userId)?.let { return@withContext it }
        try {
            coroutineScope {
                val userDef = async { fetchArtistProfile(userId) }
                val tracksDef = async { fetchArtistTracks(userId) }
                val albumsDef = async { fetchArtistAlbums(userId) }

                val userJson = userDef.await() ?: return@coroutineScope null
                val trackData = tracksDef.await()
                val albumData = albumsDef.await()

                val tracks = trackData.tracks
                val latestTrack = trackData.latestTrack
                val latestTrackCreatedAt = trackData.latestTrackCreatedAt

                var latestAlbumId: Long? = albumData.latestAlbumId
                var latestAlbumTitle: String? = albumData.latestAlbumTitle
                var latestAlbumArtworkUrl: String? = albumData.latestAlbumArtworkUrl
                val latestAlbumCreatedAt = albumData.latestAlbumCreatedAt
                val avatarUrl = userJson.optNonNullString("avatar_url")?.replace("-large.", "-t500x500.")
                if (latestAlbumArtworkUrl == null) {
                    latestAlbumArtworkUrl = avatarUrl
                }

                val showAlbum = latestAlbumId != null && latestAlbumCreatedAt > latestTrackCreatedAt
                val latest = if (showAlbum) null else latestTrack
                if (!showAlbum) {
                    latestAlbumId = null
                    latestAlbumTitle = null
                    latestAlbumArtworkUrl = null
                }
                AppLogger.i(
                    TAG,
                    "artist ${userJson.optLong("id")}: ${tracks.size} tracks, " +
                        "latest=${if (showAlbum) "album" else "single/track"}"
                )
                val topTracks = tracks.sortedByDescending { it.playbackCount }
                Artist(
                    id = userJson.optLong("id"),
                    username = userJson.optNonNullString("username") ?: "Unknown Artist",
                    avatarUrl = avatarUrl,
                    description = userJson.optNonNullString("description"),
                    followersCount = userJson.optLong("followers_count", 0),
                    trackCount = userJson.optInt("track_count", tracks.size),
                    topTracks = topTracks,
                    latestRelease = latest,
                    latestAlbumId = latestAlbumId,
                    latestAlbumTitle = latestAlbumTitle,
                    latestAlbumArtworkUrl = latestAlbumArtworkUrl
                ).also { putCachedArtistDetails(userId, it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, AppLogger.redact("Artist details failed"), e)
            null
        }
    }

    private class TrackData(
        val tracks: List<Track>,
        val latestTrack: Track?,
        val latestTrackCreatedAt: String
    )

    private class AlbumData(
        val latestAlbumId: Long?,
        val latestAlbumTitle: String?,
        val latestAlbumArtworkUrl: String?,
        val latestAlbumCreatedAt: String
    )

    private suspend fun fetchArtistProfile(userId: Long): JSONObject? =
        callApi { cid -> request("$apiBase/users/$userId?client_id=$cid") }?.use { response ->
            if (!response.isSuccessful) return@use null
            JSONObject(NetworkBodyReader.readJson(response) ?: "{}")
        }

    private suspend fun fetchArtistTracks(userId: Long): TrackData {
        val tracks = mutableListOf<Track>()
        var latestTrack: Track? = null
        var latestTrackCreatedAt = ""
        callApi { cid -> request("$apiBase/users/$userId/tracks?limit=30&client_id=$cid") }?.use { response ->
            if (response.isSuccessful) {
                val collection = JSONObject(NetworkBodyReader.readJson(response) ?: "{}").optJSONArray("collection") ?: JSONArray()
                for (i in 0 until collection.length()) {
                    val item = collection.optJSONObject(i) ?: continue
                    val track = parseTrack(item)
                    val createdAt = item.optNonNullString("created_at").orEmpty()
                    if (createdAt > latestTrackCreatedAt) {
                        latestTrackCreatedAt = createdAt
                        latestTrack = track
                    }
                    tracks.add(track)
                }
            }
        }
        return TrackData(tracks, latestTrack, latestTrackCreatedAt)
    }

    private suspend fun fetchArtistAlbums(userId: Long): AlbumData {
        var latestAlbumId: Long? = null
        var latestAlbumTitle: String? = null
        var latestAlbumArtworkUrl: String? = null
        var latestAlbumCreatedAt = ""
        callApi { cid -> request("$apiBase/users/$userId/playlists?limit=10&client_id=$cid") }?.use { response ->
            if (response.isSuccessful) {
                val collection = JSONObject(NetworkBodyReader.readJson(response) ?: "{}").optJSONArray("collection") ?: JSONArray()
                for (i in 0 until collection.length()) {
                    val item = collection.optJSONObject(i) ?: continue
                    val isAlbum = item.optNonNullString("set_type") == "album" || item.optBoolean("is_album", false)
                    if (!isAlbum) continue
                    val createdAt = item.optNonNullString("created_at").orEmpty()
                    if (createdAt > latestAlbumCreatedAt) {
                        latestAlbumCreatedAt = createdAt
                        latestAlbumId = item.optLong("id")
                        latestAlbumTitle = item.optNonNullString("title")
                        latestAlbumArtworkUrl = item.optNonNullString("artwork_url")
                            ?.replace("-large.", "-t500x500.")
                    }
                }
            }
        }
        return AlbumData(latestAlbumId, latestAlbumTitle, latestAlbumArtworkUrl, latestAlbumCreatedAt)
    }

    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun discoveryCacheFile(): File? = cacheDir?.let { File(it, DISCOVERY_CACHE_FILE) }

    private fun parseDiscoverySections(rawJson: String): List<DiscoverySection> {
        fun firstImage(vararg values: String?): String? =
            values.firstOrNull { !it.isNullOrBlank() && it != "null" }

        val sections = mutableListOf<DiscoverySection>()
        val root = JSONObject(rawJson)
        val collection = root.optJSONArray("collection") ?: JSONArray()
        for (i in 0 until collection.length()) {
            val selection = collection.optJSONObject(i) ?: continue
            val items = selection.optJSONObject("items")?.optJSONArray("collection") ?: continue
            val mapped = mutableListOf<DiscoveryItem>()
            for (j in 0 until items.length()) {
                val item = items.optJSONObject(j) ?: continue
                val urn = item.optNonNullString("urn")
                    ?.takeIf { it.startsWith("soundcloud:system-playlists:") || it.startsWith("trending-by-genre") }
                val user = item.optJSONObject("user")
                val embeddedTracks = item.optJSONArray("tracks")
                val embeddedTrack = embeddedTracks?.optJSONObject(0)
                val artwork = firstImage(
                    item.optNonNullString("artwork_url"),
                    item.optNonNullString("calculated_artwork_url"),
                    embeddedTrack?.optNonNullString("artwork_url"),
                    embeddedTrack?.optJSONObject("user")?.optNonNullString("avatar_url"),
                    user?.optNonNullString("avatar_url")
                )
                if (artwork == null && urn != null) {
                    AppLogger.w(TAG, "discovery: no artwork for urn=$urn kind=${item.optNonNullString("kind")}")
                }
                mapped.add(
                    DiscoveryItem(
                        playlistId = if (urn == null) item.optLong("id").takeIf { it > 0 } else null,
                        urn = urn,
                        title = item.optNonNullString("title") ?: item.optNonNullString("short_title").orEmpty(),
                        subtitle = item.optNonNullString("short_description")
                            ?: item.optNonNullString("description")
                            ?: user?.optNonNullString("username"),
                        artworkUrl = artwork,
                        trackCount = embeddedTracks?.length() ?: item.optInt("track_count", 0)
                    )
                )
            }
            if (mapped.isNotEmpty()) {
                sections.add(
                    DiscoverySection(
                        title = selection.optNonNullString("title")
                            ?: selection.optNonNullString("tracking_feature_name").orEmpty(),
                        items = mapped
                    )
                )
            }
        }
        return sections
    }

    private suspend fun fetchDiscoveryFromNetwork(): List<DiscoverySection> {
        var sections: List<DiscoverySection> = emptyList()
        callApi { cid -> request("$apiBase/mixed-selections?client_id=$cid") }?.use { response ->
            if (!response.isSuccessful) return emptyList()
            val raw = NetworkBodyReader.readJson(response) ?: return emptyList()
            val parsed = parseDiscoverySections(raw)
            if (parsed.isNotEmpty()) {
                sections = parsed
                discoveryCache = parsed
                runCatching { discoveryCacheFile()?.writeText(raw) }
                AppLogger.i(TAG, "discovery: ${parsed.size} sections fetched")
            }
        }
        return sections
    }

    suspend fun getDiscovery(): List<DiscoverySection> = withContext(Dispatchers.IO) {
        discoveryCache?.let {
            AppLogger.d(TAG, "discovery: cache hit (${it.size} sections)")
            return@withContext it
        }

        val diskCached = runCatching {
            val file = discoveryCacheFile()
            if (file != null && file.exists()) parseDiscoverySections(file.readText()) else emptyList()
        }.getOrDefault(emptyList())

        if (diskCached.isNotEmpty()) {
            discoveryCache = diskCached
            AppLogger.d(TAG, "discovery: disk cache hit (${diskCached.size} sections), refreshing in bg")
            bgScope.launch {
                runCatching { fetchDiscoveryFromNetwork() }
            }
            return@withContext diskCached
        }

        try {
            fetchDiscoveryFromNetwork()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, AppLogger.redact("Discovery failed"), e)
            emptyList()
        }
    }

    suspend fun getPlaylistTracks(playlistId: Long): List<Track> = withContext(Dispatchers.IO) {
        getCachedPlaylistTracks(playlistId, null)?.let { return@withContext it }
        val tracks = mutableListOf<Track>()
        try {
            val items = mutableListOf<JSONObject>()
            callApi { cid -> request("$apiBase/playlists/$playlistId?client_id=$cid") }?.use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val array = JSONObject(NetworkBodyReader.readJson(response) ?: "{}").optJSONArray("tracks") ?: JSONArray()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    items.add(item)
                }
            }

            AppLogger.d(TAG, "playlist $playlistId: ${items.size} embedded items")
            val stubIds = items.mapNotNull { item ->
                val user = item.optJSONObject("user")
                if (user == null || item.optNonNullString("title").isNullOrEmpty()) item.optLong("id").takeIf { it > 0 } else null
            }
            val resolved = fetchTracksByIds(stubIds)

            AppLogger.i(TAG, "playlist $playlistId: ${stubIds.size} stubs → ${resolved.size} resolved")
            for (item in items) {
                val id = item.optLong("id")
                val resolvedTrack = resolved[id]
                if (resolvedTrack != null) {
                    if (resolvedTrack.artist != "Unknown Artist") tracks.add(resolvedTrack)
                } else {
                    val parsed = parseTrack(item)
                    if (parsed.artist != "Unknown Artist") tracks.add(parsed)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, AppLogger.redact("Playlist tracks failed"), e)
        }
        if (tracks.isNotEmpty()) putCachedPlaylistTracks(playlistId, null, tracks)
        tracks
    }

    suspend fun getSystemPlaylistTracks(urn: String): List<Track> = withContext(Dispatchers.IO) {
        getCachedPlaylistTracks(null, urn)?.let { return@withContext it }
        val tracks = mutableListOf<Track>()
        try {
            val encodedUrn = URLEncoder.encode(urn, "UTF-8")
            val ids = mutableListOf<Long>()
            callApi { cid -> request("$apiBase/system-playlists/$encodedUrn?client_id=$cid") }?.use { response ->
                if (!response.isSuccessful) return@withContext emptyList()
                val root = JSONObject(NetworkBodyReader.readJson(response) ?: "{}")
                val array = root.optJSONArray("tracks") ?: root.optJSONObject("items")?.optJSONArray("collection") ?: JSONArray()
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i)?.optJSONObject("track") ?: array.optJSONObject(i) ?: continue
                    val id = item.optLong("id")
                    if (id > 0) ids.add(id)
                }
            }
            val resolved = fetchTracksByIds(ids)
            for (id in ids) {
                resolved[id]?.let { tracks.add(it) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SoundCloudParser.DeepScanRequiredException) {
            throw e
        } catch (e: Exception) {
            AppLogger.e(TAG, AppLogger.redact("System playlist failed"), e)
        }
        AppLogger.i(TAG, "system playlist: ${tracks.size} tracks")
        if (tracks.isNotEmpty()) putCachedPlaylistTracks(null, urn, tracks)
        tracks
    }

    @Synchronized
    private fun getCachedTrack(id: Long): Track? {
        val entry = trackCache[id] ?: return null
        if (System.currentTimeMillis() - entry.atMs > TRACK_CACHE_TTL_MS) {
            trackCache.remove(id)
            return null
        }
        return entry.track
    }

    @Synchronized
    private fun putCachedTrack(track: Track) {
        if (track.id > 0 && track.transcodings.isNotEmpty()) {
            trackCache[track.id] = TrackCacheEntry(track, System.currentTimeMillis())
        }
    }

    private suspend fun fetchTracksByIds(ids: List<Long>): Map<Long, Track> {
        if (ids.isEmpty()) return emptyMap()
        val resolved = LinkedHashMap<Long, Track>()
        val missing = mutableListOf<Long>()
        for (id in ids) {
            val cached = getCachedTrack(id)
            if (cached != null) resolved[id] = cached else missing.add(id)
        }
        if (missing.isEmpty()) return resolved

        val chunkSemaphore = Semaphore(3)
        val loadedChunks = coroutineScope {
            missing.chunked(50).filter { it.isNotEmpty() }.map { chunk ->
                async {
                    chunkSemaphore.withPermit {
                        val chunkTracks = mutableListOf<Track>()
                        callApi { cid -> request("$apiBase/tracks?ids=${chunk.joinToString(",")}&client_id=$cid") }?.use { response ->
                            if (!response.isSuccessful) return@use
                            val array = JSONArray(NetworkBodyReader.readJson(response) ?: "[]")
                            for (i in 0 until array.length()) {
                                val item = array.optJSONObject(i) ?: continue
                                chunkTracks.add(parseTrack(item))
                            }
                        }
                        chunkTracks
                    }
                }
            }.awaitAll()
        }
        for (chunkTracks in loadedChunks) {
            for (track in chunkTracks) {
                resolved[track.id] = track
            }
        }
        return resolved
    }

    private fun request(url: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", SoundCloudParser.DESKTOP_UA)
        .build()

    private fun JSONObject.optNonNullString(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }

    private fun parseTrack(json: JSONObject): Track {
        val user = json.optJSONObject("user")
        val media = json.optJSONObject("media")
        val transList = mutableListOf<Transcoding>()

        if (media != null) {
            val transArray = media.optJSONArray("transcodings") ?: JSONArray()
            for (i in 0 until transArray.length()) {
                val t = transArray.optJSONObject(i) ?: continue
                val format = t.optJSONObject("format")
                val url = t.optNonNullString("url") ?: continue
                transList.add(
                    Transcoding(
                        url = url,
                        preset = t.optNonNullString("preset").orEmpty(),
                        duration = t.optLong("duration"),
                        formatProtocol = format?.optNonNullString("protocol") ?: "progressive",
                        mimeType = format?.optNonNullString("mime_type") ?: "audio/mpeg"
                    )
                )
            }
        }

        val artwork = json.optNonNullString("artwork_url")
            ?: user?.optNonNullString("avatar_url")

        return Track(
            id = json.optLong("id"),
            title = json.optNonNullString("title").orEmpty(),
            artist = user?.optNonNullString("username") ?: "Unknown Artist",
            artistId = user?.optLong("id") ?: 0L,
            artistAvatarUrl = user?.optNonNullString("avatar_url"),
            durationMs = json.optLong("duration"),
            artworkUrl = artwork?.replace("-large.", "-t500x500."),
            waveformUrl = json.optNonNullString("waveform_url"),
            permalinkUrl = json.optNonNullString("permalink_url"),
            playbackCount = json.optLong("playback_count", 0),
            likesCount = json.optLong("likes_count", 0),
            transcodings = transList
        ).also { putCachedTrack(it) }
    }

    private fun parseArtist(json: JSONObject): Artist = Artist(
        id = json.optLong("id"),
        username = json.optNonNullString("username") ?: "Unknown Artist",
        avatarUrl = json.optNonNullString("avatar_url")?.replace("-large.", "-t500x500."),
        description = json.optNonNullString("description"),
        followersCount = json.optLong("followers_count", 0),
        trackCount = json.optInt("track_count", 0)
    )

    private fun parsePlaylist(json: JSONObject): Playlist {
        val user = json.optJSONObject("user")
        return Playlist(
            id = json.optLong("id"),
            title = json.optNonNullString("title").orEmpty(),
            user = user?.optNonNullString("username") ?: "Unknown",
            artworkUrl = json.optNonNullString("artwork_url")?.replace("-large.", "-t500x500."),
            trackCount = json.optInt("track_count", 0)
        )
    }
}
