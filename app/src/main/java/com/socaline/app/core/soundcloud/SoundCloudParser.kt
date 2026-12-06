package com.socaline.app.core.soundcloud

import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.network.UrlValidator
import com.socaline.app.core.storage.SettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import org.json.JSONObject
import java.util.regex.Pattern

class SoundCloudParser(
    private val client: OkHttpClient,
    private val settings: SettingsRepository? = null,
    private val mobileBaseUrl: String = "https://m.soundcloud.com",
    private val desktopBaseUrl: String = "https://soundcloud.com",
    private val apiBaseUrl: String = "https://api-v2.soundcloud.com"
) {
    companion object {
        private const val TAG = "SCParser"

        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/UD1A.230804.049) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.6099.144 Mobile Safari/537.36"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"

        // Dynamic client_id extraction only, no static tokens

        private val SCRIPT_PATTERNS = listOf(
            Pattern.compile("<script[^>]+src=[\"'](https://[^\'\"]*(?:sndcdn\\.com|snd-cdn)[^\'\"]*\\.js)[\"']", Pattern.CASE_INSENSITIVE),
            Pattern.compile("<script[^>]+src=[\"'](/assets/[^\'\"]*\\.js)[\"']", Pattern.CASE_INSENSITIVE),
            Pattern.compile("https://[a-zA-Z0-9-.]+(?:sndcdn\\.com|snd-cdn)[a-zA-Z0-9/_.-]*\\.js", Pattern.CASE_INSENSITIVE)
        )

        private val CLIENT_ID_PATTERNS = listOf(
            Pattern.compile("client_id[:=][\"']([a-zA-Z0-9_-]{32})[\"']"),
            Pattern.compile("client_id\\s*:\\s*[\"']([a-zA-Z0-9]{32})[\"']"),
            Pattern.compile("clientId\\s*:\\s*[\"']([a-zA-Z0-9]{32})[\"']"),
            Pattern.compile("[,{]client_id:\"([a-zA-Z0-9]{32})\""),
            Pattern.compile("\"clientId\":\"([a-zA-Z0-9]{32})\""),
            Pattern.compile("client_id=([a-zA-Z0-9]{32})")
        )
    }

    class DeepScanRequiredException(
        message: String = "Обычный способ извлечения токена SoundCloud не сработал. Требуется согласие пользователя на глубокое сканирование."
    ) : Exception(message)

    @Volatile
    private var cachedClientId: String? = null
    @Volatile
    private var cacheTimestamp: Long = 0
    private val cacheTtlMs: Long
        get() = (settings?.keyCacheHours ?: 24) * 60 * 60 * 1000L

    // Параллельные callApi (async-профиль артиста, чанки плейлистов) не должны
    // стартовать по два скрейпа одновременно: один решает, второй ждёт кэш.
    private val resolutionMutex = kotlinx.coroutines.sync.Mutex()

    suspend fun getClientId(forceRefresh: Boolean = false, allowDeepScan: Boolean = false): String = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedClientId != null && (now - cacheTimestamp < cacheTtlMs)) {
            AppLogger.d(TAG, "client_id: memory cache hit")
            return@withContext cachedClientId!!
        }

        if (!forceRefresh && settings != null) {
            val stored = settings.cachedClientId
            val storedAt = settings.cachedClientIdAt
            if (!stored.isNullOrBlank() && storedAt > 0 && now - storedAt < cacheTtlMs) {
                saveCache(stored)
                AppLogger.d(TAG, "client_id: prefs cache hit, age=${(now - storedAt) / 60000}м")
                return@withContext stored
            }
        }

        resolutionMutex.withLock {
            // Двойная проверка: пока ждали лок, соседний вызов мог уже решить задачу.
            val lockedNow = System.currentTimeMillis()
            if (!forceRefresh && cachedClientId != null && (lockedNow - cacheTimestamp < cacheTtlMs)) {
                AppLogger.d(TAG, "client_id: resolved by parallel call while waiting lock")
                return@withLock cachedClientId!!
            }

            AppLogger.i(TAG, "client_id: resolving (force=$forceRefresh, deepScanAllowed=$allowDeepScan)")

            // Tier 1 + Tier 2: Race Mobile & Desktop scraping in parallel
            val fastCid: String? = coroutineScope {
                val ch = Channel<String?>(2)
                val jobs = listOf(
                    launch { ch.send(scrapeMobile()) },
                    launch { ch.send(scrapeDesktop()) }
                )
                var winner: String? = null
                for (i in 0 until 2) {
                    val candidate = ch.receive()
                    if (candidate != null && winner == null) {
                        winner = candidate
                        jobs.forEach { it.cancel() }
                        break
                    }
                }
                ch.close()
                winner
            }
            if (fastCid != null) {
                AppLogger.i(TAG, "client_id: parallel fast scrape OK")
                saveCache(fastCid)
                return@withLock fastCid
            }
            AppLogger.d(TAG, "client_id: fast scrapes failed")

            // Fast methods failed: prompt user before launching heavy deep scanner!
            if (!allowDeepScan) {
                AppLogger.w(TAG, "client_id: fast methods failed → deep scan requires user consent")
                throw DeepScanRequiredException()
            }

            // Tier 3: Deep Auto-Scanner across all script chunks (executed strictly with user consent)
            AppLogger.w(TAG, "client_id: deep scan starting (user consented)")
            val deepCid = deepScan()
            if (deepCid != null) {
                AppLogger.i(TAG, "client_id: deep scan OK")
                saveCache(deepCid)
                return@withLock deepCid
            }

            AppLogger.e(TAG, "client_id: deep scan found nothing")
            throw IllegalStateException("Глубокое сканирование не смогло обнаружить рабочий ключ SoundCloud")
        }
    }

    suspend fun runDeepScan(): Boolean = withContext(Dispatchers.IO) {
        val cid = deepScan()
        if (cid != null && validateClientId(cid)) {
            saveCache(cid)
            true
        } else false
    }

    private fun saveCache(cid: String) {
        cachedClientId = cid
        cacheTimestamp = System.currentTimeMillis()
        settings?.let {
            it.cachedClientId = cid
            it.cachedClientIdAt = cacheTimestamp
        }
    }

    fun invalidateClientId() {
        cachedClientId = null
        cacheTimestamp = 0
        settings?.let {
            it.cachedClientId = null
            it.cachedClientIdAt = 0
        }
    }

    fun validateClientId(clientId: String): Boolean {
        if (clientId.length < 20) return false
        val url = "$apiBaseUrl/search/tracks?q=test&limit=1&client_id=$clientId"
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DESKTOP_UA)
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return false
                val body = NetworkBodyReader.readJson(response) ?: return false
                val json = JSONObject(body)
                json.has("collection")
            }
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun scrapeFromHost(baseUrl: String, userAgent: String, maxScripts: Int): String? {
        val request = Request.Builder()
            .url(baseUrl)
            .header("User-Agent", userAgent)
            .build()
        return try {
            val html = client.newCall(request).execute().use { NetworkBodyReader.readJson(it) } ?: return null
            extractClientId(html)?.let { return it }
            val scripts = extractScriptUrls(html, baseUrl).takeLast(maxScripts).reversed()
            for (batch in scripts.chunked(3)) {
                val found = coroutineScope {
                    val ch = Channel<String?>(batch.size)
                    val jobs = batch.map { scriptUrl ->
                        launch(Dispatchers.IO) {
                            val cid = try {
                                val sReq = Request.Builder().url(scriptUrl).header("User-Agent", userAgent).build()
                                val js = client.newCall(sReq).execute().use { NetworkBodyReader.readJson(it) }
                                js?.let { extractClientId(it) }
                            } catch (_: Exception) {
                                null
                            }
                            ch.send(cid)
                        }
                    }
                    var winner: String? = null
                    for (i in 0 until batch.size) {
                        val candidate = ch.receive()
                        if (candidate != null && winner == null) {
                            winner = candidate
                            jobs.forEach { it.cancel() }
                            break
                        }
                    }
                    ch.close()
                    winner
                }
                if (found != null) return found
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun scrapeMobile(): String? = scrapeFromHost(mobileBaseUrl, MOBILE_UA, 6)

    private suspend fun scrapeDesktop(): String? = scrapeFromHost(desktopBaseUrl, DESKTOP_UA, 8)

    private fun deepScan(): String? {
        for ((hostIdx, host) in listOf(desktopBaseUrl to DESKTOP_UA, mobileBaseUrl to MOBILE_UA).withIndex()) {
            val req = Request.Builder().url(host.first).header("User-Agent", host.second).build()
            AppLogger.d(TAG, "deep scan: fetching host ${hostIdx + 1}/2")
            val html = try {
                client.newCall(req).execute().use { NetworkBodyReader.readJson(it) }
            } catch (_: Exception) { null } ?: continue

            val scripts = extractScriptUrls(html, host.first)
            AppLogger.d(TAG, "deep scan: ${scripts.size} scripts found on host ${hostIdx + 1}")
            for ((scriptIdx, scriptUrl) in scripts.withIndex()) {
                AppLogger.d(TAG, "deep scan: script ${scriptIdx + 1}/${scripts.size}")
                val sReq = Request.Builder().url(scriptUrl).header("User-Agent", host.second).build()
                val js = try {
                    client.newCall(sReq).execute().use { NetworkBodyReader.readJson(it) }
                } catch (_: Exception) { null } ?: continue

                val cid = extractClientId(js)
                if (cid != null && validateClientId(cid)) {
                    AppLogger.i(TAG, "deep scan: client_id found in script ${scriptIdx + 1}")
                    return cid
                }
            }
        }
        return null
    }

    fun extractScriptUrls(html: String, baseUrl: String): List<String> {
        val baseParsed = baseUrl.toHttpUrlOrNull()
        val scripts = mutableListOf<String>()
        for (pattern in SCRIPT_PATTERNS) {
            val matcher = pattern.matcher(html)
            while (matcher.find()) {
                var url = matcher.group(if (matcher.groupCount() >= 1) 1 else 0) ?: continue
                if (url.startsWith("/")) {
                    url = baseUrl.removeSuffix("/") + url
                }
                val parsed = url.toHttpUrlOrNull() ?: continue
                val sameTestBase = baseParsed != null && !baseParsed.isHttps && parsed.host == baseParsed.host
                val allowedProd = UrlValidator.parseHttpsUrl(url, *UrlValidator.SOUNDCLOUD_SCRIPT_DOMAINS) != null
                if ((allowedProd || sameTestBase) && !scripts.contains(url) && parsed.encodedPath.endsWith(".js")) {
                    scripts.add(url)
                }
            }
        }
        return scripts
    }

    fun extractClientId(jsText: String): String? {
        for (pattern in CLIENT_ID_PATTERNS) {
            val matcher = pattern.matcher(jsText)
            while (matcher.find()) {
                val candidate = matcher.group(1)
                if (candidate != null && candidate.length == 32) {
                    return candidate
                }
            }
        }
        return null
    }
}

internal object NetworkBodyReader {
    const val HTML_JSON_CAP_BYTES = 8L * 1024 * 1024
    const val TEXT_CAP_BYTES = 2L * 1024 * 1024
    private val SAFE_SEGMENT = Regex("^[A-Za-z0-9_-]+$")

    fun isSafeSegment(value: String): Boolean = SAFE_SEGMENT.matches(value)

    fun readJson(response: Response): String? = read(response, HTML_JSON_CAP_BYTES)

    fun readText(response: Response): String? = read(response, TEXT_CAP_BYTES)

    fun withinTextCap(value: String): Boolean =
        value.toByteArray(Charsets.UTF_8).size <= TEXT_CAP_BYTES

    private fun read(response: Response, cap: Long): String? {
        val body = response.body ?: return null
        val declared = body.contentLength()
        if (declared > 0L && declared > cap) return null
        val buffer = Buffer()
        val source = body.source()
        var total = 0L
        try {
            while (true) {
                val read = source.read(buffer, 8192L)
                if (read == -1L) break
                total += read
                if (total > cap) return null
            }
        } finally {
            source.close()
        }
        return buffer.readUtf8()
    }
}
