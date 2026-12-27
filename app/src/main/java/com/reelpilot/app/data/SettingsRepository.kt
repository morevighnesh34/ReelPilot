package com.reelpilot.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.reelpilot.app.settings.AppSettings
import com.reelpilot.app.settings.ListeningMode
import com.reelpilot.app.settings.AutoScrollMode
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.reelPilotSettings by preferencesDataStore(name = "reelpilot_settings")

class SettingsRepository(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.reelPilotSettings)

    val settings: Flow<AppSettings> = store.data.catch { error ->
        if (error is IOException) emit(emptyPreferences()) else throw error
    }.map { p ->
        AppSettings(
            intervalSeconds = p[INTERVAL] ?: 15,
            gestureDurationMs = p[DURATION] ?: 350,
            language = p[LANGUAGE] ?: "en-IN",
            overlayOpacity = p[OPACITY] ?: 0.9f,
            overlayScale = p[SCALE] ?: 1f,
            soundFeedback = false,
            vibrationFeedback = p[VIBRATION] ?: true,
            listeningMode = runCatching { ListeningMode.valueOf(p[MODE] ?: "PUSH_TO_TALK") }.getOrDefault(ListeningMode.PUSH_TO_TALK),
            autoScrollDefault = p[DEFAULT_AUTO] ?: false,
            otherAppsEnabled = p[OTHER_APPS] ?: false,
            autoScrollMode = runCatching { AutoScrollMode.valueOf(p[AUTO_MODE].orEmpty()) }.getOrDefault(AutoScrollMode.TIMER),
            voiceFeedback = p[VOICE_FEEDBACK] ?: false,
            fastCommands = p[FAST_COMMANDS] ?: true,
            scrollWhilePaused = p[SCROLL_PAUSED_VIDEO] ?: false
        ).validated()
    }

    suspend fun save(settings: AppSettings) {
        val s = settings.validated()
        store.edit { p ->
            p[INTERVAL] = s.intervalSeconds; p[DURATION] = s.gestureDurationMs
            p[LANGUAGE] = s.language; p[OPACITY] = s.overlayOpacity; p[SCALE] = s.overlayScale
            p[SOUND] = s.soundFeedback; p[VIBRATION] = s.vibrationFeedback
            p[MODE] = s.listeningMode.name; p[DEFAULT_AUTO] = s.autoScrollDefault
            p[OTHER_APPS] = s.otherAppsEnabled
            p[AUTO_MODE] = s.autoScrollMode.name; p[VOICE_FEEDBACK] = s.voiceFeedback
            p[FAST_COMMANDS] = s.fastCommands; p[SCROLL_PAUSED_VIDEO] = s.scrollWhilePaused
        }
    }
    companion object {
        private val INTERVAL = intPreferencesKey("interval_seconds")
        private val DURATION = intPreferencesKey("gesture_duration_ms")
        private val LANGUAGE = stringPreferencesKey("language")
        private val OPACITY = floatPreferencesKey("overlay_opacity")
        private val SCALE = floatPreferencesKey("overlay_scale")
        private val SOUND = booleanPreferencesKey("sound_feedback")
        private val VIBRATION = booleanPreferencesKey("vibration_feedback")
        private val MODE = stringPreferencesKey("listening_mode")
        private val DEFAULT_AUTO = booleanPreferencesKey("auto_default")
        private val OTHER_APPS = booleanPreferencesKey("other_apps")
        private val AUTO_MODE = stringPreferencesKey("auto_scroll_mode")
        private val VOICE_FEEDBACK = booleanPreferencesKey("voice_feedback")
        private val FAST_COMMANDS = booleanPreferencesKey("fast_commands")
        private val SCROLL_PAUSED_VIDEO = booleanPreferencesKey("scroll_while_paused")
    }
}
