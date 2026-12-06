package com.socaline.app.core.storage

import android.content.Context
import android.content.SharedPreferences
import com.socaline.app.core.locale.LocaleHelper
import com.socaline.app.core.soundcloud.models.AudioQuality
import com.socaline.app.core.soundcloud.models.SearchTab

class SettingsRepository(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("socaline_settings", Context.MODE_PRIVATE)

    companion object {
        private const val KEY_AUDIO_QUALITY = "audio_quality"
        private const val KEY_DEFAULT_SEARCH_TAB = "default_search_tab"
        private const val KEY_LAST_SEARCH_QUERY = "last_search_query"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val KEY_LYRICS_CACHE_DAYS = "lyrics_cache_days"
        private const val KEY_COUNTDOWN_THRESHOLD_SEC = "countdown_threshold_sec"
        private const val KEY_DOWNLOAD_PATH = "download_path"
        private const val KEY_AUTOPLAY_RELATED = "autoplay_related"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_KEY_CACHE_HOURS = "key_cache_hours"
        private const val KEY_CACHED_CLIENT_ID = "cached_client_id"
        private const val KEY_CACHED_CLIENT_ID_AT = "cached_client_id_at"
        private const val KEY_AUDIO_BUFFER_MS = "audio_buffer_ms"
        private const val KEY_AUDIO_FOCUS = "audio_focus"
        private const val KEY_DRM_SKIP_DELAY_SEC = "drm_skip_delay_seconds"
        private const val KEY_HANDLE_NOISY = "handle_noisy"
        private const val KEY_REPEAT_MODE = "repeat_mode"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_PROVIDER_ORDER = "lyrics_provider_order"
        private const val KEY_PROVIDER_ENABLED = "lyrics_provider_enabled"
        private const val KEY_LOG_LEVEL = "log_level"
        private const val KEY_FONT_SCALE = "font_scale"
        private const val KEY_IMAGE_QUALITY = "image_quality"

        val IMAGE_QUALITIES = listOf("low", "medium", "high")

        const val REPEAT_OFF = 0
        const val REPEAT_ONE = 1
        const val REPEAT_ALL = 2
        val KEY_CACHE_OPTIONS = listOf(1, 6, 24, 168)
        val PROVIDER_IDS = listOf("lrclib", "musixmatch", "lrcred", "netease", "kugou", "petitlyrics", "genius")
        val DEFAULT_PROVIDER_ORDER = PROVIDER_IDS.joinToString(",")
    }

    var audioQuality: AudioQuality
        get() {
            val name = prefs.getString(KEY_AUDIO_QUALITY, AudioQuality.AUTO.name) ?: AudioQuality.AUTO.name
            return runCatching { AudioQuality.valueOf(name) }.getOrDefault(AudioQuality.AUTO)
        }
        set(value) = prefs.edit().putString(KEY_AUDIO_QUALITY, value.name).apply()

    var defaultSearchTab: SearchTab
        get() {
            val name = prefs.getString(KEY_DEFAULT_SEARCH_TAB, SearchTab.ALL.name) ?: SearchTab.ALL.name
            return runCatching { SearchTab.valueOf(name) }.getOrDefault(SearchTab.ALL)
        }
        set(value) = prefs.edit().putString(KEY_DEFAULT_SEARCH_TAB, value.name).apply()

    var lastSearchQuery: String
        get() = prefs.getString(KEY_LAST_SEARCH_QUERY, "") ?: ""
        set(value) = prefs.edit().putString(KEY_LAST_SEARCH_QUERY, value).apply()

    var searchHistory: List<String>
        get() = prefs.getString(KEY_SEARCH_HISTORY, "").orEmpty()
            .split('\n')
            .filter { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_SEARCH_HISTORY, value.joinToString("\n")).apply()

    var lyricsCacheRetentionDays: Int
        get() = prefs.getInt(KEY_LYRICS_CACHE_DAYS, 30)
        set(value) = prefs.edit().putInt(KEY_LYRICS_CACHE_DAYS, value).apply()

    var countdownThresholdSec: Int
        get() = prefs.getInt(KEY_COUNTDOWN_THRESHOLD_SEC, 5)
        set(value) = prefs.edit().putInt(KEY_COUNTDOWN_THRESHOLD_SEC, value).apply()

    var downloadPath: String
        get() = MediaStorageHelper.sanitizeDownloadPath(
            appContext,
            prefs.getString(KEY_DOWNLOAD_PATH, null) ?: MediaStorageHelper.defaultDownloadPath(appContext)
        )
        set(value) = prefs.edit()
            .putString(KEY_DOWNLOAD_PATH, MediaStorageHelper.sanitizeDownloadPath(appContext, value))
            .apply()

    var autoPlayRelated: Boolean
        get() = prefs.getBoolean(KEY_AUTOPLAY_RELATED, true)
        set(value) = prefs.edit().putBoolean(KEY_AUTOPLAY_RELATED, value).apply()

    var appLanguage: String
        get() = prefs.getString(KEY_APP_LANGUAGE, LocaleHelper.LANGUAGE_SYSTEM)
            ?: LocaleHelper.LANGUAGE_SYSTEM
        set(value) = prefs.edit().putString(KEY_APP_LANGUAGE, value).apply()

    var keyCacheHours: Int
        get() {
            val value = prefs.getInt(KEY_KEY_CACHE_HOURS, 24)
            return if (value in KEY_CACHE_OPTIONS) value else 24
        }
        set(value) = prefs.edit().putInt(KEY_KEY_CACHE_HOURS, value).apply()

    var cachedClientId: String?
        get() = prefs.getString(KEY_CACHED_CLIENT_ID, null)
        set(value) = prefs.edit().putString(KEY_CACHED_CLIENT_ID, value).apply()

    var cachedClientIdAt: Long
        get() = prefs.getLong(KEY_CACHED_CLIENT_ID_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_CACHED_CLIENT_ID_AT, value).apply()

    var audioBufferMs: Int
        get() = prefs.getInt(KEY_AUDIO_BUFFER_MS, 1500).coerceIn(250, 5000)
        set(value) = prefs.edit().putInt(KEY_AUDIO_BUFFER_MS, value.coerceIn(250, 5000)).apply()

    var audioFocusEnabled: Boolean
        get() = prefs.getBoolean(KEY_AUDIO_FOCUS, true)
        set(value) = prefs.edit().putBoolean(KEY_AUDIO_FOCUS, value).apply()

    var drmSkipDelaySeconds: Int
        get() = prefs.getInt(KEY_DRM_SKIP_DELAY_SEC, 3).coerceIn(0, 10)
        set(value) = prefs.edit().putInt(KEY_DRM_SKIP_DELAY_SEC, value.coerceIn(0, 10)).apply()

    var handleAudioNoisy: Boolean
        get() = prefs.getBoolean(KEY_HANDLE_NOISY, true)
        set(value) = prefs.edit().putBoolean(KEY_HANDLE_NOISY, value).apply()

    var repeatMode: Int
        get() = prefs.getInt(KEY_REPEAT_MODE, REPEAT_OFF).coerceIn(REPEAT_OFF, REPEAT_ALL)
        set(value) = prefs.edit().putInt(KEY_REPEAT_MODE, value.coerceIn(REPEAT_OFF, REPEAT_ALL)).apply()

    var shuffleEnabled: Boolean
        get() = prefs.getBoolean(KEY_SHUFFLE, false)
        set(value) = prefs.edit().putBoolean(KEY_SHUFFLE, value).apply()

    var lyricsProviderOrder: String
        get() = normalizeList(prefs.getString(KEY_PROVIDER_ORDER, DEFAULT_PROVIDER_ORDER), DEFAULT_PROVIDER_ORDER)
        set(value) = prefs.edit().putString(KEY_PROVIDER_ORDER, normalizeList(value, DEFAULT_PROVIDER_ORDER)).apply()

    var lyricsProviderEnabled: String
        get() = normalizeList(prefs.getString(KEY_PROVIDER_ENABLED, DEFAULT_PROVIDER_ORDER), DEFAULT_PROVIDER_ORDER)
        set(value) = prefs.edit().putString(KEY_PROVIDER_ENABLED, normalizeList(value, DEFAULT_PROVIDER_ORDER)).apply()

    var logLevel: String
        get() = prefs.getString(KEY_LOG_LEVEL, "INFO") ?: "INFO"
        set(value) = prefs.edit().putString(KEY_LOG_LEVEL, value).apply()

    /** Масштаб текста: 0.8–1.3 от базовой M3 шкалы. */
    var fontScale: Float
        get() = prefs.getFloat(KEY_FONT_SCALE, 1f).coerceIn(0.8f, 1.3f)
        set(value) = prefs.edit().putFloat(KEY_FONT_SCALE, value.coerceIn(0.8f, 1.3f)).apply()

    /** Качество картинок SC (варианты URL: t67x67 / t120x120 / t500x500). */
    var imageQuality: String
        get() = prefs.getString(KEY_IMAGE_QUALITY, "medium") ?: "medium"
        set(value) = prefs.edit()
            .putString(KEY_IMAGE_QUALITY, if (value in IMAGE_QUALITIES) value else "medium")
            .apply()

    private fun normalizeList(raw: String?, fallback: String): String {
        if (raw.isNullOrBlank()) return fallback
        val known = raw.split(",").map { it.trim() }.filter { it in PROVIDER_IDS }
        val fallbackIds = fallback.split(",").filter { it in PROVIDER_IDS }
        val ordered = known.distinct() + fallbackIds.filterNot { it in known }
        return if (ordered.isEmpty()) fallback else ordered.joinToString(",")
    }
}
