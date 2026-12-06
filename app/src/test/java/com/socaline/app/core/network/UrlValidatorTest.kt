package com.socaline.app.core.network

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Тесты UrlValidator против актуального API (matchesAnyDomain, isSafeHlsResourceUrl, parseHttpsUrl). */
class UrlValidatorTest {

    @Test
    fun validatesAllowedHosts() {
        assertTrue(UrlValidator.matchesAnyDomain("api-v2.soundcloud.com", UrlValidator.SOUNDCLOUD_STREAM_DOMAINS))
        assertTrue(UrlValidator.matchesAnyDomain("cf-media.sndcdn.com", UrlValidator.SOUNDCLOUD_STREAM_DOMAINS))
        assertFalse(UrlValidator.matchesAnyDomain("evil.com", UrlValidator.SOUNDCLOUD_STREAM_DOMAINS))
        assertFalse(UrlValidator.matchesAnyDomain("soundcloud.com.attacker.com", UrlValidator.SOUNDCLOUD_STREAM_DOMAINS))
    }

    @Test
    fun rejectsLocalAndLoopbackAddresses() {
        assertFalse(UrlValidator.isSafePublicHost("localhost"))
        assertFalse(UrlValidator.isSafePublicHost("127.0.0.1"))
        assertFalse(UrlValidator.isSafePublicHost("192.168.1.1"))
        assertFalse(UrlValidator.isSafePublicHost("10.0.0.1"))
        assertFalse(UrlValidator.isSafePublicHost("::1"))
        assertTrue(UrlValidator.isSafePublicHost("api.soundcloud.com"))
    }

    @Test
    fun validatesHlsResource() {
        assertTrue(UrlValidator.isSafeHlsResourceUrl("https://cf-media.sndcdn.com/playlist.m3u8", null))
        assertFalse(UrlValidator.isSafeHlsResourceUrl("http://cf-media.sndcdn.com/playlist.m3u8", null))
        assertFalse(UrlValidator.isSafeHlsResourceUrl("https://evil.com/playlist.m3u8", null))
        assertFalse(UrlValidator.isSafeHlsResourceUrl(null, null))
        val base = "https://media-ssl.example.com/x.m3u8".toHttpUrlOrNull()
        assertTrue(UrlValidator.isSafeHlsResourceUrl("https://media-ssl.example.com/seg0.ts", base))
        assertFalse(UrlValidator.isSafeHlsResourceUrl("https://other.com/seg0.ts", base))
    }

    @Test
    fun parseHttpsUrlAppliesSchemeAndDomainRules() {
        assertNull(UrlValidator.parseHttpsUrl(null))
        assertNull(UrlValidator.parseHttpsUrl("  "))
        assertNull(UrlValidator.parseHttpsUrl("http://soundcloud.com/page"))
        assertNull(UrlValidator.parseHttpsUrl("https://evil.com/page", "soundcloud.com"))
        assertEquals(
            "https://soundcloud.com/page",
            UrlValidator.parseHttpsUrl("https://soundcloud.com/page", "soundcloud.com").toString()
        )
    }

    @Test
    fun recognizesSoundCloudWebUrls() {
        assertTrue(UrlValidator.isSoundCloudWebUrl("https://soundcloud.com/artist/track"))
        assertTrue(UrlValidator.isSoundCloudWebUrl("https://on.soundcloud.com/abc123"))
        assertTrue(UrlValidator.isSoundCloudWebUrl("http://snd.sc/abc123"))
        assertFalse(UrlValidator.isSoundCloudWebUrl("https://evil.com/track"))
        assertFalse(UrlValidator.isSoundCloudWebUrl("not a url"))
        assertFalse(UrlValidator.isSoundCloudWebUrl(null))
    }

    @Test
    fun durationMatchesCloseBoundary() {
        assertTrue(UrlValidator.durationMatchesClose(100_000, 105_000))
        assertFalse(UrlValidator.durationMatchesClose(100_000, 121_000))
        assertTrue(UrlValidator.durationMatchesClose(0, 999))
    }
}
