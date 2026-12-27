package com.reelpilot.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.reelpilot.app.settings.AppSettings
import com.reelpilot.app.settings.ListeningMode
import com.reelpilot.app.settings.AutoScrollMode
import androidx.datastore.preferences.core.booleanPreferencesKey
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SettingsRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun defaultsAreSafe() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(temporary.root, "defaults.preferences_pb") }
            assertEquals(AppSettings(), SettingsRepository(store).settings.first())
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }
    @Test fun persistsAllSettingsAcrossStoreRecreation() = runBlocking {
        val file = File(temporary.root, "persist.preferences_pb")
        val expected = AppSettings(27, 600, "en-GB", 0.6f, 1.2f, false, false, ListeningMode.HANDS_FREE, true, true,
            AutoScrollMode.SMART, voiceFeedback = true, fastCommands = false, scrollWhilePaused = true)
        val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val first = SettingsRepository(PreferenceDataStoreFactory.create(scope = firstScope) { file })
            first.save(expected); assertEquals(expected, first.settings.first())
        } finally { firstScope.coroutineContext[Job]!!.cancelAndJoin() }
        val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val second = SettingsRepository(PreferenceDataStoreFactory.create(scope = secondScope) { file })
            assertEquals(expected, second.settings.first())
        } finally { secondScope.coroutineContext[Job]!!.cancelAndJoin() }
    }
    @Test fun invalidSettingsAreClampedBeforeSaving() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = SettingsRepository(PreferenceDataStoreFactory.create(scope = scope) { File(temporary.root, "invalid.preferences_pb") })
            repo.save(AppSettings(-5, 99999, "xx", Float.NaN, Float.POSITIVE_INFINITY))
            val actual = repo.settings.first()
            assertEquals(3, actual.intervalSeconds); assertEquals(1500, actual.gestureDurationMs)
            assertEquals("en-IN", actual.language); assertEquals(0.9f, actual.overlayOpacity); assertEquals(1f, actual.overlayScale)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }
    @Test fun invalidStoredValuesHaveSafeFallbacks() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(temporary.root, "legacy.preferences_pb") }
            store.edit { it[intPreferencesKey("interval_seconds")] = 999; it[stringPreferencesKey("listening_mode")] = "UNKNOWN"; it[stringPreferencesKey("language")] = "unknown" }
            val actual = SettingsRepository(store).settings.first()
            assertEquals(120, actual.intervalSeconds); assertEquals(ListeningMode.PUSH_TO_TALK, actual.listeningMode); assertEquals("en-IN", actual.language)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }
    @Test fun intervalAndOverlayValidationHandlesBothBounds() {
        assertEquals(120, AppSettings(intervalSeconds = Int.MAX_VALUE).validated().intervalSeconds)
        assertEquals(3, AppSettings(intervalSeconds = Int.MIN_VALUE).validated().intervalSeconds)
        assertEquals(150, AppSettings(gestureDurationMs = 0).validated().gestureDurationMs)
        assertEquals(0.35f, AppSettings(overlayOpacity = -1f).validated().overlayOpacity)
        assertEquals(1.25f, AppSettings(overlayScale = 10f).validated().overlayScale)
    }
    @Test fun legacyEnabledSoundSettingCannotRestoreScrollTones() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val store = PreferenceDataStoreFactory.create(scope = scope) { File(temporary.root, "v1.preferences_pb") }
            store.edit { it[booleanPreferencesKey("sound_feedback")] = true }
            val actual = SettingsRepository(store).settings.first()
            assertFalse(actual.soundFeedback); assertFalse(actual.voiceFeedback)
            assertEquals(AutoScrollMode.TIMER, actual.autoScrollMode)
            assertFalse(actual.scrollWhilePaused); assertTrue(actual.fastCommands)
        } finally { scope.coroutineContext[Job]!!.cancelAndJoin() }
    }
}
