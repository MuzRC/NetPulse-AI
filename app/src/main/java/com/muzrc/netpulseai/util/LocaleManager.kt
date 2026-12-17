package com.muzrc.netpulseai.util

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.annotation.StringRes
import com.muzrc.netpulseai.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class AppLanguage(val key: String, @StringRes val labelRes: Int) {
    SYSTEM("system", R.string.lang_system),
    ENGLISH("en", R.string.lang_english),
    MALAY("ms", R.string.lang_malay);

    companion object {
        fun fromKey(key: String?): AppLanguage =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: ENGLISH
    }
}

/**
 * Lightweight on-device locale manager supporting System / English / Malay
 * with English as the default language, without requiring AppCompat.
 */
object LocaleManager {

    private const val PREFS_NAME = "netpulse_locale_prefs"
    private const val KEY_LANGUAGE = "app_language"

    @Volatile
    private var initialized = false

    private val _languageFlow = MutableStateFlow(AppLanguage.ENGLISH)
    val languageFlow: StateFlow<AppLanguage> = _languageFlow.asStateFlow()

    fun init(context: Context) {
        val saved = readFromPrefs(context)
        _languageFlow.value = saved
        initialized = true
        Locale.setDefault(resolveLocale(saved))
    }

    fun getSavedLanguage(context: Context): AppLanguage {
        val saved = readFromPrefs(context)
        if (!initialized) {
            _languageFlow.value = saved
            initialized = true
        }
        return saved
    }

    fun setLanguage(context: Context, language: AppLanguage) {
        runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LANGUAGE, language.key)
                .commit()
        }
        _languageFlow.value = language
        initialized = true
        Locale.setDefault(resolveLocale(language))
    }

    fun resolveLocale(language: AppLanguage): Locale {
        return when (language) {
            AppLanguage.ENGLISH -> Locale.ENGLISH
            AppLanguage.MALAY -> Locale("ms")
            AppLanguage.SYSTEM -> {
                val systemLocale = runCatching {
                    Resources.getSystem().configuration.locales[0]
                }.getOrDefault(Locale.ENGLISH)
                if (systemLocale.language.equals("ms", ignoreCase = true)) {
                    Locale("ms")
                } else {
                    Locale.ENGLISH
                }
            }
        }
    }

    fun resolveLocale(context: Context): Locale = resolveLocale(getSavedLanguage(context))

    fun wrapContext(base: Context): Context {
        val targetLocale = resolveLocale(getSavedLanguage(base))
        Locale.setDefault(targetLocale)
        val config = Configuration(base.resources.configuration).apply {
            setLocale(targetLocale)
            setLocales(LocaleList(targetLocale))
            setLayoutDirection(targetLocale)
        }
        return base.createConfigurationContext(config)
    }

    fun localizedContext(context: Context): Context = wrapContext(context)

    private fun readFromPrefs(context: Context): AppLanguage {
        return runCatching {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            AppLanguage.fromKey(prefs.getString(KEY_LANGUAGE, AppLanguage.ENGLISH.key))
        }.getOrDefault(AppLanguage.ENGLISH)
    }
}
