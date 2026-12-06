package com.socaline.app.core.soundcloud

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * JVM-зеркало tests/test_sc_parser.py: извлечение client_id, consent-gate
 * глубокого сканирования и валидация ключа — против реального Kotlin-кода.
 */
class SoundCloudParserTest {

    /** Синтетическая фикстура 32 символов — не реальный ключ, уходит только в MockWebServer. */
    private val testCid = "a".repeat(32)

    private lateinit var server: MockWebServer
    private val ok = OkHttpClient()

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

    private inline fun <T> assertThrows(block: () -> T): Exception {
        try {
            block()
        } catch (e: Exception) {
            return e
        }
        fail("Ожидалось исключение")
        throw IllegalStateException()
    }

    /** Зеркало: SC Desktop HTML Script Regex. */
    @Test
    fun extractsScriptUrlsFromDesktopHtml() {
        val parser = parser(emptyMap())
        val html = "<html><head></head><body>" +
            "<script src=\"https://a-v2.sndcdn.com/assets/0-449e75ca.js\"></script>" +
            "<script src=\"https://a-v2.sndcdn.com/assets/app-19417855.js\"></script>" +
            "</body></html>"
        val scripts = parser.extractScriptUrls(html, "https://soundcloud.com")
        assertEquals(2, scripts.size)
        assertTrue(scripts.contains("https://a-v2.sndcdn.com/assets/0-449e75ca.js"))
        assertTrue(scripts.contains("https://a-v2.sndcdn.com/assets/app-19417855.js"))
    }

    /** Зеркало: SC Client ID Extract Regex (+варианты записи и мусор). */
    @Test
    fun extractsClientIdFromJsVariants() {
        val parser = parser(emptyMap())
        val cid = testCid
        assertEquals(cid, parser.extractClientId("var foo = {client_id:\"$cid\",version:\"1.0\"};"))
        assertEquals(cid, parser.extractClientId("window.__config = {client_id: \"$cid\"};"))
        assertEquals(cid, parser.extractClientId("config={clientId:\"$cid\"}"))
        assertEquals(cid, parser.extractClientId("\"clientId\":\"$cid\""))
        assertEquals(cid, parser.extractClientId("https://api.soundcloud.com/tracks?client_id=$cid&limit=1"))
        assertNull(parser.extractClientId("client_id:\"tooshort\""))
        assertNull(parser.extractClientId("no token here"))
    }

    /** Зеркало: валидация ключа на search API (200 -> ок, 401 -> отказ). */
    @Test
    fun validatesClientIdAgainstSearchApi() {
        var api: () -> MockResponse = { MockResponse().setBody("{\"collection\":[]}") }
        val parser = parser(mapOf("/api/search" to { api() }))
        assertTrue(parser.validateClientId(testCid))
        api = { MockResponse().setResponseCode(401) }
        assertFalse(parser.validateClientId(testCid))
    }

    /** Зеркало: SC User Consent Enforcement — без согласия глубокий скан не запускается. */
    @Test
    fun consentGateThrowsWithoutDeepScan() {
        val parser = parser(emptyMap())
        val e = assertThrows {
            runBlocking { parser.getClientId(allowDeepScan = false) }
        }
        assertTrue(e is SoundCloudParser.DeepScanRequiredException)
    }

    /** Зеркало: SC Live Client ID Resolution — быстрый скрейп с инлайн-ключом + кэш. */
    @Test
    fun resolvesClientIdFromFastScrapeAndCaches() {
        val cid = testCid
        val parser = parser(
            mapOf(
                "/m" to { MockResponse().setBody("<html><script>var c={client_id:\"$cid\"};</script></html>") },
                "/d" to { MockResponse().setResponseCode(404) },
            )
        )
        assertEquals(cid, runBlocking { parser.getClientId() })
        val afterFirst = server.requestCount
        assertEquals(cid, runBlocking { parser.getClientId() })
        assertEquals(afterFirst, server.requestCount)
    }

    /** Зеркало: Tier 3 — глубокий скан по согласию: страница -> скрипт -> валидация. */
    @Test
    fun deepScanAfterConsentResolvesAndValidates() {
        val cid = testCid
        var desktopRequests = 0
        val parser = parser(
            mapOf(
                "/m" to { MockResponse().setResponseCode(404) },
                "/d/assets" to { MockResponse().setBody("window.__sc={client_id:\"$cid\"};") },
                "/d" to {
                    synchronized(this@SoundCloudParserTest) {
                        desktopRequests++
                        if (desktopRequests <= 1) MockResponse().setResponseCode(404)
                        else MockResponse().setBody("<html><script src=\"/assets/app-19417855.js\"></script></html>")
                    }
                },
                "/api/search" to { MockResponse().setBody("{\"collection\":[]}") },
            )
        )
        assertEquals(cid, runBlocking { parser.getClientId(allowDeepScan = true) })
    }

    /** Ограничения NetworkBodyReader: лимит размера и безопасные сегменты. */
    @Test
    fun readerCapsAndSafeSegments() {
        assertFalse(NetworkBodyReader.withinTextCap("x".repeat(NetworkBodyReader.TEXT_CAP_BYTES.toInt() + 1)))
        assertTrue(NetworkBodyReader.withinTextCap("x".repeat(1024)))
        assertTrue(NetworkBodyReader.isSafeSegment("abc_123-XYZ"))
        assertFalse(NetworkBodyReader.isSafeSegment("bad/../path"))
        assertEquals(8L * 1024 * 1024, NetworkBodyReader.HTML_JSON_CAP_BYTES)
    }
}
