package com.socaline.app.core.locale

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.core.app.LocaleManagerCompat
import java.util.Locale

object LocaleHelper {
    const val LANGUAGE_SYSTEM = "system"
    private const val DEFAULT_LANGUAGE = "en"

    data class Language(
        val tag: String,
        val displayName: String,
        val englishName: String
    )

    fun getSystemLocale(context: Context): Locale? {
        val systemLocales = LocaleManagerCompat.getSystemLocales(context)
        return if (systemLocales.size() > 0) systemLocales.get(0) else null
    }

    fun availableLanguages(context: Context): List<Language> {
        val tags = LinkedHashSet<String>()
        tags.add(DEFAULT_LANGUAGE)
        tags.add("ru")
        for (tag in LocaleRegistry.tags) {
            if (tag.length in 2..3 && tag.all { it.isLetter() }) {
                tags.add(tag.lowercase(Locale.ROOT))
            }
        }
        return tags.map { tag ->
            val locale = Locale(tag)
            Language(
                tag = tag,
                displayName = locale.getDisplayName(locale).replaceFirstChar { it.uppercase(locale) },
                englishName = locale.getDisplayName(Locale.ENGLISH).replaceFirstChar { it.uppercase(Locale.ENGLISH) }
            )
        }
    }

    fun resolveLanguageTag(context: Context, stored: String?): String {
        if (stored != null && stored != LANGUAGE_SYSTEM) return stored
        val systemLanguage = getSystemLocale(context)?.language?.lowercase(Locale.ROOT)
        val available = availableLanguages(context).map { it.tag }
        return if (systemLanguage != null && systemLanguage in available) systemLanguage else DEFAULT_LANGUAGE
    }

    fun wrapContext(context: Context, languageTag: String): Context {
        val locale = Locale.forLanguageTag(languageTag)
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return context.createConfigurationContext(config)
    }
}
