package com.socaline.app.core.network

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.InetAddress
import kotlin.math.abs

/**
 * Централизованная валидация внешних URL перед выполнением сетевых запросов.
 * Защищает от небезопасных схем (http/file/javascript), приватных адресов и открытых редиректов.
 */
internal object UrlValidator {
    val SOUNDCLOUD_STREAM_DOMAINS = arrayOf(
        "soundcloud.com",
        "soundcloud.cloud",
        "sndcdn.com",
        "akamaized.net",
        "cloudfront.net"
    )
    val SOUNDCLOUD_SCRIPT_DOMAINS = arrayOf(
        "soundcloud.com",
        "sndcdn.com",
        "snd-cdn.com"
    )
    val GENIUS_DOMAINS = arrayOf("genius.com")

    private val IPV4_LITERAL = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")

    fun parseHttpsUrl(rawUrl: String?, vararg allowedDomains: String): HttpUrl? {
        if (rawUrl.isNullOrBlank()) return null
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return null
        if (!parsed.isHttps) return null
        val host = parsed.host
        if (!isSafePublicHost(host)) return null
        if (allowedDomains.isNotEmpty() && !matchesAnyDomain(host, allowedDomains)) return null
        return parsed
    }

    fun isSoundCloudWebUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        val parsed = rawUrl.trim().toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "https" && parsed.scheme != "http") return false
        return matchesAnyDomain(parsed.host, arrayOf("soundcloud.com", "snd.sc"))
    }

    fun matchesDomain(host: String, domain: String): Boolean =
        host.equals(domain, ignoreCase = true) ||
            host.endsWith(".$domain", ignoreCase = true)

    fun matchesAnyDomain(host: String, domains: Array<out String>): Boolean =
        domains.any { matchesDomain(host, it) }

    /**
     * Отбрасывает localhost, внутренние суффиксы и IP-литералы локальных/приватных сетей.
     * Не выполняет DNS-запрос, чтобы не блокировать вызывающий поток.
     */
    fun isSafePublicHost(host: String): Boolean {
        val lower = host.trim('[', ']').lowercase()
        if (lower.isEmpty()) return false
        if (lower == "localhost" || lower.endsWith(".localhost") ||
            lower.endsWith(".local") || lower.endsWith(".internal")
        ) {
            return false
        }
        val looksLikeIpLiteral = IPV4_LITERAL.matches(lower) || lower.contains(':')
        if (!looksLikeIpLiteral) return true
        return try {
            isSafePublicAddress(InetAddress.getByName(lower))
        } catch (_: Exception) {
            false
        }
    }

    fun isSafePublicAddress(addr: InetAddress): Boolean =
        !(addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress ||
            isUniqueLocalIpv6(addr))

    private fun isUniqueLocalIpv6(addr: InetAddress): Boolean {
        val bytes = addr.address
        // fc00::/7 (Unique Local IPv6 Unicast)
        return bytes.size == 16 && (bytes[0].toInt() and 0xFE) == 0xFC
    }

    /** Валидация URL сегментов HLS: https, не приватный хост, либо тот же хост, либо доверенный CDN. */
    fun isSafeHlsResourceUrl(url: String?, baseMediaUrl: HttpUrl?): Boolean {
        val parsed = parseHttpsUrl(url) ?: return false
        if (matchesAnyDomain(parsed.host, SOUNDCLOUD_STREAM_DOMAINS)) return true
        return baseMediaUrl != null && parsed.host.equals(baseMediaUrl.host, ignoreCase = true)
    }

    fun durationMatchesClose(aMs: Long, bMs: Long, toleranceMs: Long = 10_000L): Boolean =
        aMs <= 0L || bMs <= 0L || abs(aMs - bMs) <= toleranceMs
}
