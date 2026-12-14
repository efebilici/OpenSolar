package io.github.efebilici.opensolar.data

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "opensolar_settings")

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class CompanionSettings(
    val backgroundEnabled: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val otpFilter: Boolean = true,
    val callsEnabled: Boolean = false,
    val musicEnabled: Boolean = false,
    val relayPaused: Boolean = false,
    val watchCallMode: Boolean = false,
    val allowedPackages: Set<String> = emptySet(),
)

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext
    private val themeKey = stringPreferencesKey("theme")
    private val backgroundKey = booleanPreferencesKey("companion_background")
    private val notificationsKey = booleanPreferencesKey("companion_notifications")
    private val otpFilterKey = booleanPreferencesKey("companion_otp_filter")
    private val callsKey = booleanPreferencesKey("companion_calls")
    private val musicKey = booleanPreferencesKey("companion_music")
    private val relayPausedKey = booleanPreferencesKey("companion_relay_paused")
    private val watchCallModeKey = booleanPreferencesKey("companion_watch_call_mode")
    private val allowedPackagesKey = stringSetPreferencesKey("companion_allowed_packages")

    val theme: Flow<ThemeMode> = appContext.dataStore.data.map { preferences ->
        runCatching {
            ThemeMode.valueOf(preferences[themeKey] ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
    }

    val companion: Flow<CompanionSettings> = appContext.dataStore.data.map { preferences ->
        CompanionSettings(
            backgroundEnabled = preferences[backgroundKey] ?: false,
            notificationsEnabled = preferences[notificationsKey] ?: false,
            otpFilter = preferences[otpFilterKey] ?: true,
            callsEnabled = preferences[callsKey] ?: false,
            musicEnabled = preferences[musicKey] ?: false,
            relayPaused = preferences[relayPausedKey] ?: false,
            watchCallMode = preferences[watchCallModeKey] ?: false,
            allowedPackages = preferences[allowedPackagesKey] ?: emptySet(),
        )
    }

    suspend fun setTheme(mode: ThemeMode) {
        appContext.dataStore.edit { preferences -> preferences[themeKey] = mode.name }
    }

    suspend fun setBackgroundEnabled(enabled: Boolean) {
        appContext.dataStore.edit { preferences -> preferences[backgroundKey] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        appContext.dataStore.edit { preferences -> preferences[notificationsKey] = enabled }
    }

    suspend fun setOtpFilter(enabled: Boolean) {
        appContext.dataStore.edit { preferences -> preferences[otpFilterKey] = enabled }
    }

    suspend fun setCallsEnabled(enabled: Boolean) {
        appContext.dataStore.edit { preferences -> preferences[callsKey] = enabled }
    }

    suspend fun setMusicEnabled(enabled: Boolean) {
        appContext.dataStore.edit { preferences -> preferences[musicKey] = enabled }
    }

    suspend fun setRelayPaused(paused: Boolean) {
        appContext.dataStore.edit { preferences -> preferences[relayPausedKey] = paused }
    }

    suspend fun setWatchCallMode(enabled: Boolean) {
        appContext.dataStore.edit { preferences -> preferences[watchCallModeKey] = enabled }
    }

    suspend fun setAppAllowed(packageName: String, allowed: Boolean) {
        appContext.dataStore.edit { preferences ->
            val current = preferences[allowedPackagesKey] ?: emptySet()
            preferences[allowedPackagesKey] = if (allowed) {
                current + packageName
            } else {
                current - packageName
            }
        }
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
