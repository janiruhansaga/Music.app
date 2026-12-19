package com.example.data.preferences

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

private val Context.jhMusicDataStore by preferencesDataStore(name = "jh_music_prefs")

enum class AudioQuality(val label: String, val targetMaxKbps: Int) {
    LOW("Data Saver (~64 kbps)", 72),
    MEDIUM("Normal (~128 kbps)", 140),
    HIGH("High (Best Available)", Int.MAX_VALUE),
}

enum class SnowfallMode(val label: String) {
    ON_OPEN("On App Open"),
    ALWAYS("Always On"),
    PERIODIC("Periodic"),
}

enum class AppColorPalette(val label: String) {
    CRIMSON_NIGHT("Crimson Night"),
    OCEAN_CYAN("Ocean Pulse"),
    ROYAL_AMETHYST("Royal Violet"),
    EMERALD_AURORA("Emerald Neon"),
    SUNSET_AMBER("Sunset Gold"),
    ROSE_SAKURA("Rose Quartz"),
    MIDNIGHT_MONO("Silver Mono"),
}

data class UserPreferences(
    val autoplayEnabled: Boolean = true,
    val audioQuality: AudioQuality = AudioQuality.HIGH,
    val equalizerEnabled: Boolean = false,
    val equalizerPreset: String = "Flat",
    val bassBoostStrength: Int = 0,
    val updateFeedUrl: String = "",
    val glassUiEnabled: Boolean = false,
    val colorPalette: AppColorPalette = AppColorPalette.CRIMSON_NIGHT,
    val guestModeEnabled: Boolean = false,
    val recentCommuteStopsJson: String = "",
    val commuteVoiceLanguage: String = "BOTH",
    val shareListeningActivity: Boolean = true,
    val crossfadeSeconds: Int = 0,
    val gaplessPlaybackEnabled: Boolean = true,
    val shakeToSkipEnabled: Boolean = false,
    val shakeSensitivity: Int = 2, // 1 = Gentle, 2 = Normal, 3 = Firm
    val snowfallEnabled: Boolean = true,
    val snowfallMode: SnowfallMode = SnowfallMode.ON_OPEN,
    val snowfallIntervalSeconds: Int = 30,
    val snowfallScale: Float = 1.0f,
    val appWideScreenProtection: Boolean = false,
    val lastDismissedUpdateVersionCode: Int = 0,
    val lastDismissedUpdateVersionName: String = "",
)

@Singleton
class AppPreferencesRepository @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val preferences: Flow<UserPreferences> = context.jhMusicDataStore.data.map { prefs ->
        UserPreferences(
            autoplayEnabled = prefs[KEY_AUTOPLAY] ?: true,
            audioQuality = AudioQuality.entries.find { it.name == prefs[KEY_AUDIO_QUALITY] }
                ?: AudioQuality.HIGH,
            equalizerEnabled = prefs[KEY_EQ_ENABLED] ?: false,
            equalizerPreset = prefs[KEY_EQ_PRESET] ?: "Flat",
            bassBoostStrength = (prefs[KEY_BASS_BOOST] ?: 0).coerceIn(0, 1000),
            updateFeedUrl = prefs[KEY_UPDATE_FEED_URL] ?: "",
            glassUiEnabled = prefs[KEY_GLASS_UI] ?: false,
            colorPalette = AppColorPalette.entries.find { it.name == prefs[KEY_COLOR_PALETTE] }
                ?: AppColorPalette.CRIMSON_NIGHT,
            guestModeEnabled = prefs[KEY_GUEST_MODE] ?: false,
            recentCommuteStopsJson = prefs[KEY_RECENT_COMMUTE_STOPS] ?: "",
            commuteVoiceLanguage = prefs[KEY_COMMUTE_VOICE_LANGUAGE] ?: "BOTH",
            shareListeningActivity = prefs[KEY_SHARE_LISTENING_ACTIVITY] ?: true,
            crossfadeSeconds = (prefs[KEY_CROSSFADE_SECONDS] ?: 0).coerceIn(0, 12),
            gaplessPlaybackEnabled = prefs[KEY_GAPLESS_PLAYBACK] ?: true,
            shakeToSkipEnabled = prefs[KEY_SHAKE_TO_SKIP] ?: false,
            shakeSensitivity = (prefs[KEY_SHAKE_SENSITIVITY] ?: 2).coerceIn(1, 3),
            snowfallEnabled = prefs[KEY_SNOWFALL_ENABLED] ?: true,
            snowfallMode = SnowfallMode.entries.find { it.name == prefs[KEY_SNOWFALL_MODE] }
                ?: SnowfallMode.ON_OPEN,
            snowfallIntervalSeconds = (prefs[KEY_SNOWFALL_INTERVAL_SECONDS] ?: 30).coerceIn(10, 600),
            snowfallScale = (prefs[KEY_SNOWFALL_SCALE] ?: 1.0f).coerceIn(0.5f, 2.2f),
            appWideScreenProtection = prefs[KEY_APP_WIDE_SCREEN_PROTECTION] ?: false,
            lastDismissedUpdateVersionCode = prefs[KEY_LAST_DISMISSED_UPDATE_CODE] ?: 0,
            lastDismissedUpdateVersionName = prefs[KEY_LAST_DISMISSED_UPDATE_NAME] ?: "",
        )
    }

    suspend fun setAutoplayEnabled(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_AUTOPLAY] = enabled }
    }

    suspend fun setAudioQuality(quality: AudioQuality) {
        context.jhMusicDataStore.edit { it[KEY_AUDIO_QUALITY] = quality.name }
    }

    suspend fun setEqualizerEnabled(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_EQ_ENABLED] = enabled }
    }

    suspend fun setEqualizerPreset(preset: String) {
        context.jhMusicDataStore.edit { it[KEY_EQ_PRESET] = preset }
    }

    suspend fun setBassBoostStrength(strength: Int) {
        context.jhMusicDataStore.edit { it[KEY_BASS_BOOST] = strength.coerceIn(0, 1000) }
    }

    suspend fun setUpdateFeedUrl(url: String) {
        context.jhMusicDataStore.edit { it[KEY_UPDATE_FEED_URL] = url.trim() }
    }

    suspend fun setGlassUiEnabled(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_GLASS_UI] = enabled }
    }

    suspend fun setColorPalette(palette: AppColorPalette) {
        context.jhMusicDataStore.edit { it[KEY_COLOR_PALETTE] = palette.name }
    }

    suspend fun setGuestModeEnabled(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_GUEST_MODE] = enabled }
    }

    suspend fun setRecentCommuteStopsJson(json: String) {
        context.jhMusicDataStore.edit { it[KEY_RECENT_COMMUTE_STOPS] = json }
    }

    suspend fun setCommuteVoiceLanguage(language: String) {
        context.jhMusicDataStore.edit { it[KEY_COMMUTE_VOICE_LANGUAGE] = language }
    }

    suspend fun setShareListeningActivity(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_SHARE_LISTENING_ACTIVITY] = enabled }
    }

    suspend fun setCrossfadeSeconds(seconds: Int) {
        context.jhMusicDataStore.edit { it[KEY_CROSSFADE_SECONDS] = seconds.coerceIn(0, 12) }
    }

    suspend fun setGaplessPlaybackEnabled(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_GAPLESS_PLAYBACK] = enabled }
    }

    suspend fun setShakeToSkipEnabled(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_SHAKE_TO_SKIP] = enabled }
    }

    suspend fun setShakeSensitivity(level: Int) {
        context.jhMusicDataStore.edit { it[KEY_SHAKE_SENSITIVITY] = level.coerceIn(1, 3) }
    }

    suspend fun setSnowfallEnabled(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_SNOWFALL_ENABLED] = enabled }
    }

    suspend fun setSnowfallMode(mode: SnowfallMode) {
        context.jhMusicDataStore.edit { it[KEY_SNOWFALL_MODE] = mode.name }
    }

    suspend fun setSnowfallIntervalSeconds(seconds: Int) {
        context.jhMusicDataStore.edit { it[KEY_SNOWFALL_INTERVAL_SECONDS] = seconds.coerceIn(10, 600) }
    }

    suspend fun setSnowfallScale(scale: Float) {
        context.jhMusicDataStore.edit { it[KEY_SNOWFALL_SCALE] = scale.coerceIn(0.5f, 2.2f) }
    }

    suspend fun setAppWideScreenProtection(enabled: Boolean) {
        context.jhMusicDataStore.edit { it[KEY_APP_WIDE_SCREEN_PROTECTION] = enabled }
    }

    suspend fun setLastDismissedUpdate(versionCode: Int, versionName: String) {
        context.jhMusicDataStore.edit { prefs ->
            val prevCode = prefs[KEY_LAST_DISMISSED_UPDATE_CODE] ?: 0
            if (versionCode >= prevCode) {
                prefs[KEY_LAST_DISMISSED_UPDATE_CODE] = versionCode
                prefs[KEY_LAST_DISMISSED_UPDATE_NAME] = versionName.trim()
            }
        }
    }

    /**
     * Returns a stable, Firestore-rule-compliant identifier (`^[a-zA-Z0-9_\-]+$`, <= 64 chars)
     * uniquely identifying this device installation for multi-device session sync.
     */
    suspend fun getOrCreateDeviceSessionId(): String {
        val existing = context.jhMusicDataStore.data.first()[KEY_DEVICE_SESSION_ID]
            ?.trim()
            ?.takeIf { it.isNotBlank() && it.matches(DEVICE_ID_REGEX) }
        if (existing != null) return existing

        val generated = "dev_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        context.jhMusicDataStore.edit { prefs ->
            val current = prefs[KEY_DEVICE_SESSION_ID]
                ?.trim()
                ?.takeIf { it.isNotBlank() && it.matches(DEVICE_ID_REGEX) }
            if (current == null) {
                prefs[KEY_DEVICE_SESSION_ID] = generated
            }
        }
        return context.jhMusicDataStore.data.first()[KEY_DEVICE_SESSION_ID]
            ?.trim()
            ?.takeIf { it.isNotBlank() && it.matches(DEVICE_ID_REGEX) }
            ?: generated
    }

    companion object {
        private val DEVICE_ID_REGEX = Regex("^[a-zA-Z0-9_\\-]{1,64}$")

        fun currentDeviceDisplayName(): String {
            val manufacturer = Build.MANUFACTURER.orEmpty().trim()
            val model = Build.MODEL.orEmpty().trim()
            val combined = when {
                model.isBlank() && manufacturer.isBlank() -> "Android Device"
                manufacturer.isBlank() -> model
                model.startsWith(manufacturer, ignoreCase = true) -> model
                else -> "${manufacturer.replaceFirstChar { it.uppercase() }} $model"
            }
            return combined.trim().ifBlank { "Android Device" }.take(80)
        }

        fun currentDeviceOsVersion(): String {
            val release = Build.VERSION.RELEASE.orEmpty().trim()
            return if (release.isNotBlank()) "Android $release".take(30) else "Android"
        }

        private val KEY_AUTOPLAY = booleanPreferencesKey("autoplay_enabled")
        private val KEY_AUDIO_QUALITY = stringPreferencesKey("audio_quality")
        private val KEY_EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        private val KEY_EQ_PRESET = stringPreferencesKey("eq_preset")
        private val KEY_BASS_BOOST = intPreferencesKey("bass_boost_strength")
        private val KEY_UPDATE_FEED_URL = stringPreferencesKey("update_feed_url")
        private val KEY_GLASS_UI = booleanPreferencesKey("glass_ui_enabled")
        private val KEY_COLOR_PALETTE = stringPreferencesKey("color_palette")
        private val KEY_GUEST_MODE = booleanPreferencesKey("guest_mode_enabled")
        private val KEY_RECENT_COMMUTE_STOPS = stringPreferencesKey("recent_commute_stops_json")
        private val KEY_COMMUTE_VOICE_LANGUAGE = stringPreferencesKey("commute_voice_language")
        private val KEY_SHARE_LISTENING_ACTIVITY = booleanPreferencesKey("share_listening_activity")
        private val KEY_CROSSFADE_SECONDS = intPreferencesKey("crossfade_seconds")
        private val KEY_GAPLESS_PLAYBACK = booleanPreferencesKey("gapless_playback_enabled")
        private val KEY_SHAKE_TO_SKIP = booleanPreferencesKey("shake_to_skip_enabled")
        private val KEY_SHAKE_SENSITIVITY = intPreferencesKey("shake_sensitivity")
        private val KEY_SNOWFALL_ENABLED = booleanPreferencesKey("snowfall_enabled")
        private val KEY_SNOWFALL_MODE = stringPreferencesKey("snowfall_mode")
        private val KEY_SNOWFALL_INTERVAL_SECONDS = intPreferencesKey("snowfall_interval_seconds")
        private val KEY_SNOWFALL_SCALE = floatPreferencesKey("snowfall_scale")
        private val KEY_APP_WIDE_SCREEN_PROTECTION = booleanPreferencesKey("app_wide_screen_protection")
        private val KEY_LAST_DISMISSED_UPDATE_CODE = intPreferencesKey("last_dismissed_update_version_code")
        private val KEY_LAST_DISMISSED_UPDATE_NAME = stringPreferencesKey("last_dismissed_update_version_name")
        private val KEY_DEVICE_SESSION_ID = stringPreferencesKey("device_session_id")
    }
}
