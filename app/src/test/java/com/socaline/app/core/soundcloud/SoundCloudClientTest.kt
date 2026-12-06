package com.socaline.app.core.soundcloud

import com.socaline.app.core.soundcloud.models.Artist
import com.socaline.app.core.soundcloud.models.Playlist
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.core.soundcloud.models.Transcoding
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * JVM-зеркало tests/test_sc_parser.py: поиск и резолв stream URL
 * через реальный SoundCloudClient с MockWebServer.
 */
class SoundCloudClientTest {

    private lateinit var server: MockWebServer
    private val ok = OkHttpClient()

    /** Синтетическая фикстура 32 символов — не реальный ключ, уходит только в MockWebServer. */
    private val cid = "a".repeat(32)

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun parser(routes: Map<String, () -> MockResponse>): SoundCloudParser {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty()
                val route = routes.entries.firstOrNull { path.startsWith(it.key) }
                return route?.value?.invoke() ?: MockResponse().setResponseCode(404)
            }
        }
        return SoundCloudParser(
            client = ok,
            mobileBaseUrl = server.url("/m").toString(),
            desktopBaseUrl = server.url("/d").toString(),
            apiBaseUrl = server.url("/api").toString(),
        )
    }

    /** Прогрев ключа из мок-страницы + клиент с мок-API. */
    private fun boot(extraRoutes: Map<String, () -> MockResponse> = emptyMap()): SoundCloudClient {
        val parser = parser(
            buildMap {
                put("/m") {
                    MockResponse().setBody("<html><script>var c={client_id:\"$cid\"};</script></html>")
                }
                putAll(extraRoutes)
            }
        )
        runBlocking { parser.getClientId() }
        return SoundCloudClient(parser, ok, apiBase = server.url("/api").toString())
    }

    /** Зеркало: SC Track Search & Stream Resolve — поиск возвращает track/user/playlist. */
    @Test
    fun searchParsesTrackArtistPlaylistKinds() {
        val client = boot(
            mapOf(
                "/api/search" to {
                    MockResponse().setBody(
                        """
                        {"collection":[
                          {"kind":"track","id":123,"title":"Bohemian Rhapsody","duration":354000,
                           "playback_count":1000,"likes_count":50,
                           "user":{"id":7,"username":"Queen","avatar_url":"https://a-v2.sndcdn.com/u-large.jpg"},
                           "media":{"transcodings":[{"url":"${server.url("/t/prog")}","preset":"mp3",
                             "duration":354000,"format":{"protocol":"progressive","mime_type":"audio/mpeg"}}]}},
                          {"kind":"user","id":7,"username":"Queen","followers_count":100},
                          {"kind":"playlist","id":9,"title":"Anthology","track_count":4}
                        ]}
                        """.trimIndent()
                    )
                }
            )
        )
        val results = runBlocking { client.search("Bohemian Rhapsody", limit = 3) }
        assertEquals(3, results.size)
        val track = results[0] as Track
        assertEquals(123L, track.id)
        assertEquals("Bohemian Rhapsody", track.title)
        assertEquals("Queen", track.artist)
        assertEquals(1, track.transcodings.size)
        assertEquals("progressive", track.transcodings[0].formatProtocol)
        assertEquals("audio/mpeg", track.transcodings[0].mimeType)
        val artist = results[1] as Artist
        assertEquals("Queen", artist.username)
        val playlist = results[2] as Playlist
        assertEquals("Anthology", playlist.title)
        assertEquals(4, playlist.trackCount)

        val afterFirst = server.requestCount
        runBlocking { client.search("Bohemian Rhapsody", limit = 3) }
        assertEquals(afterFirst, server.requestCount)
    }

    /** Зеркало: SC Track Search & Stream Resolve — progressive MP3 резолвится в медиа-URL. */
    @Test
    fun resolvesProgressiveStreamUrl() {
        val client = boot(
            mapOf(
                "/t/prog" to { MockResponse().setBody("{\"url\":\"${server.url("/media/audio.mp3")}\"}") }
            )
        )
        val track = Track(
            id = 123,
            title = "Bohemian Rhapsody",
            artist = "Queen",
            artistId = 7,
            artistAvatarUrl = null,
            durationMs = 354_000,
            artworkUrl = null,
            waveformUrl = null,
            permalinkUrl = null,
            transcodings = listOf(
                Transcoding(
                    url = server.url("/t/prog").toString(),
                    preset = "mp3",
                    duration = 354_000,
                    formatProtocol = "progressive",
                    mimeType = "audio/mpeg",
                )
            )
        )
        assertEquals(server.url("/media/audio.mp3").toString(), runBlocking { client.resolveStreamUrl(track) })
    }

    /** DRM-only трек: все транскодинги зашифрованы -> исключение. */
    @Test
    fun drmOnlyTrackThrows() {
        val client = boot()
        val track = Track(
            id = 42,
            title = "Locked",
            artist = "Queen",
            artistId = 7,
            artistAvatarUrl = null,
            durationMs = 1000,
            artworkUrl = null,
            waveformUrl = null,
            permalinkUrl = null,
            transcodings = listOf(
                Transcoding(
                    url = "https://cf-media.sndcdn.com/hls.m3u8",
                    preset = "hls",
                    duration = 1000,
                    formatProtocol = "hls_encrypted",
                    mimeType = "audio/mpeg",
                )
            )
        )
        try {
            runBlocking { client.resolveStreamUrl(track) }
            fail("Ожидался DrmProtectedTrackException")
        } catch (expected: SoundCloudClient.DrmProtectedTrackException) {
            assertTrue(expected.message!!.contains("DRM"))
        }
    }

    /** Без транскодингов stream URL не резолвится. */
    @Test
    fun emptyTranscodingsReturnNull() {
        val client = boot()
        val track = Track(
            id = 43,
            title = "Silent",
            artist = "Queen",
            artistId = 7,
            artistAvatarUrl = null,
            durationMs = 1000,
            artworkUrl = null,
            waveformUrl = null,
            permalinkUrl = null,
        )
        assertNull(runBlocking { client.resolveStreamUrl(track) })
    }
}
