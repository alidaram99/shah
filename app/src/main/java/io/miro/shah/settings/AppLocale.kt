package io.miro.shah.settings

import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.os.LocaleList
import java.util.Locale

/**
 * Per-app language. Android 13+ uses the system per-app locale (also reachable from system Settings › Apps ›
 * Language, so the system is the source of truth there); older versions wrap the Activity context. Default =
 * follow the phone. Arabic and English only (res/xml/locales_config.xml).
 */
object AppLocale {
    /** Applies [lang]. On API 33+ the system recreates the Activity; below, the caller recreates it. */
    fun apply(context: Context, lang: AppLanguage) {
        if (Build.VERSION.SDK_INT >= 33) {
            val lm = context.getSystemService(LocaleManager::class.java) ?: return
            val wanted = lang.tag?.let { LocaleList.forLanguageTags(it) } ?: LocaleList.getEmptyLocaleList()
            if (lm.applicationLocales.toLanguageTags() != wanted.toLanguageTags()) lm.applicationLocales = wanted
        }
    }

    /** API 33+: what the system says the app language is (the user may have changed it in system settings). */
    fun systemChoice(context: Context): AppLanguage? {
        if (Build.VERSION.SDK_INT < 33) return null
        val lm = context.getSystemService(LocaleManager::class.java) ?: return null
        val list = lm.applicationLocales
        return if (list.isEmpty) AppLanguage.SYSTEM else AppLanguage.fromTag(list[0].language)
    }

    /** API < 33: wraps the Activity's base context with the chosen locale (no-op for [AppLanguage.SYSTEM]). */
    fun wrap(base: Context, lang: AppLanguage): Context {
        if (Build.VERSION.SDK_INT >= 33 || lang.tag == null) return base
        val locale = Locale.forLanguageTag(lang.tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocales(LocaleList(locale))
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }

    /** "ar" or "en": the language the UI is actually shown in (for the coach's answer language and update notes). */
    fun effectiveTag(context: Context): String {
        val l = context.resources.configuration.locales[0]?.language ?: Resources.getSystem().configuration.locales[0].language
        return if (l == "ar") "ar" else "en"
    }
}
