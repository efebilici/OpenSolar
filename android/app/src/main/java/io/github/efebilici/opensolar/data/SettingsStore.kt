package io.github.efebilici.opensolar.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "opensolar_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val themeKey = stringPreferencesKey("theme")

    val theme: Flow<ThemeMode> = appContext.dataStore.data.map { preferences ->
        runCatching {
            ThemeMode.valueOf(preferences[themeKey] ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
    }

    suspend fun setTheme(mode: ThemeMode) {
        appContext.dataStore.edit { preferences -> preferences[themeKey] = mode.name }
    }

    fun setLanguage(tag: String?) {
        val locales = if (tag.isNullOrBlank()) {
            LocaleListCompat.getEmptyLocaleList()
        } else {
            LocaleListCompat.forLanguageTags(tag)
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    fun currentLanguageTag(): String? =
        AppCompatDelegate.getApplicationLocales().toLanguageTags().ifBlank { null }
}
